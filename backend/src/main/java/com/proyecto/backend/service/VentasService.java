package com.proyecto.backend.service;

import com.proyecto.backend.model.DetallePedido;
import com.proyecto.backend.model.Pago;
import com.proyecto.backend.model.Pedido;
import com.proyecto.backend.repository.PagoRepository;
import com.proyecto.backend.repository.PedidoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Estadísticas de ventas del panel (pestaña «Ventas»).
 *
 * - Al cerrar cada jornada (y al arrancar, y antes del informe semanal que borra los pedidos) se
 *   guarda un resumen SIN datos personales en ventas_dia / ventas_dia_producto: total vendido y
 *   unidades de cada producto. Solo cuenta lo cobrado (pedidos con pago). Rehacer un día no duplica
 *   nada: se sustituye.
 * - La jornada en curso («Hoy») se calcula al momento desde los pedidos.
 * - Vistas: diaria (14 días), semanal (12 semanas), mensual (12 meses) y anual (todos los años).
 *   Al elegir un periodo se ve su detalle: total y unidades por producto.
 */
@Service
public class VentasService {

    private static final Logger log = LoggerFactory.getLogger(VentasService.class);
    private static final Locale ES = Locale.forLanguageTag("es-ES");
    /** Para no pedir un detalle desproporcionado (unos 10 años). */
    private static final long MAX_DIAS_DETALLE = 3700;

    public enum Vista { DIARIA, SEMANAL, MENSUAL, ANUAL }

    /** Una barra del gráfico: el periodo [desde, hasta] (jornadas, ambas incluidas) y lo vendido. */
    public record Punto(String etiqueta, LocalDate desde, LocalDate hasta, BigDecimal total) { }

    public record Resumen(BigDecimal total, BigDecimal media, String mejor, BigDecimal totalMejor) { }

    /** Gráfico: puntos de la vista y cifras de lo que se ve. {@code hayAnteriores}: se puede ir hacia atrás. */
    public record Serie(Vista vista, int atras, List<Punto> puntos, Resumen resumen, boolean hayAnteriores) { }

    public record ProductoVendido(String producto, int unidades) { }

    /** Detalle de un periodo: dinero en bruto y unidades de cada producto (de más a menos). */
    public record Detalle(LocalDate desde, LocalDate hasta, String etiqueta, BigDecimal total, List<ProductoVendido> productos) { }

    /** Lo vendido en una jornada (calculado o leído de la base de datos). */
    private record Dia(BigDecimal total, int pedidos, Map<String, Integer> unidades, Map<String, BigDecimal> importes) {
        static Dia vacio() { return new Dia(BigDecimal.ZERO, 0, new HashMap<>(), new HashMap<>()); }
    }

    private final PedidoRepository pedidos;
    private final PagoRepository pagos;
    private final HorarioService horario;
    private final JdbcTemplate jdbc;

    public VentasService(PedidoRepository pedidos, PagoRepository pagos, HorarioService horario, JdbcTemplate jdbc) {
        this.pedidos = pedidos;
        this.pagos = pagos;
        this.horario = horario;
        this.jdbc = jdbc;
    }

    // =====================================================================================
    // Cierre de jornadas
    // =====================================================================================

    /**
     * Guarda el resumen de todas las jornadas ya terminadas que aún tienen pedidos en la base de
     * datos. Se puede llamar las veces que haga falta: cada día se rehace entero.
     *
     * @return número de jornadas guardadas
     */
    @Transactional
    public synchronized int cerrarJornadas() {
        LocalDate hoy = horario.jornadaDeHoy();
        List<Pedido> anteriores = pedidos.findAnteriores(horario.inicioJornada().toOffsetDateTime());
        Map<LocalDate, Dia> porJornada = resumir(anteriores);
        porJornada.forEach(this::guardar);
        if (!porJornada.isEmpty()) {
            log.info("Ventas guardadas para {} jornada(s) anteriores a {}.", porJornada.size(), hoy);
        }
        return porJornada.size();
    }

    private void guardar(LocalDate jornada, Dia dia) {
        jdbc.update("DELETE FROM ventas_dia WHERE jornada = ?", jornada);   // sus productos se borran en cascada
        if (dia.pedidos() == 0) return;                                       // ese día no se cobró nada
        jdbc.update("INSERT INTO ventas_dia (jornada, total, pedidos) VALUES (?, ?, ?)", jornada, dia.total(), dia.pedidos());
        dia.unidades().forEach((producto, unidades) -> jdbc.update(
                "INSERT INTO ventas_dia_producto (jornada, producto, unidades, importe) VALUES (?, ?, ?, ?)",
                jornada, producto, unidades, dia.importes().get(producto)));
    }

    /** Resume pedidos por jornada. Solo los cobrados (con pago): un pedido del panel no recogido no es venta. */
    private Map<LocalDate, Dia> resumir(List<Pedido> lista) {
        Map<LocalDate, Dia> porJornada = new TreeMap<>();
        if (lista.isEmpty()) return porJornada;
        Set<UUID> cobrados = pagos.findByPedido_IdIn(lista.stream().map(Pedido::getId).toList()).stream()
                .map(Pago::getPedido).map(Pedido::getId).collect(Collectors.toSet());
        for (Pedido p : lista) {
            LocalDate jornada = horario.jornadaDe(p.getFechaPedido());
            Dia actual = porJornada.computeIfAbsent(jornada, j -> Dia.vacio());
            if (!cobrados.contains(p.getId())) continue;
            Dia nuevo = new Dia(actual.total().add(p.getTotal()), actual.pedidos() + 1, actual.unidades(), actual.importes());
            for (DetallePedido d : p.getDetalles()) {
                nuevo.unidades().merge(d.getNombreProductoHistorico(), d.getCantidad(), Integer::sum);
                nuevo.importes().merge(d.getNombreProductoHistorico(), d.getSubtotal(), BigDecimal::add);
            }
            porJornada.put(jornada, nuevo);
        }
        return porJornada;
    }

    // =====================================================================================
    // Consultas del panel
    // =====================================================================================

    /** Gráfico de la vista indicada. {@code atras}: cuántas «pantallas» hacia atrás (0 = la actual). */
    @Transactional(readOnly = true)
    public Serie serie(Vista vista, int atras) {
        int pasos = Math.max(0, Math.min(atras, 500));
        LocalDate hoy = horario.jornadaDeHoy();
        List<Punto> periodos = periodos(vista, pasos, hoy);
        LocalDate desde = periodos.get(0).desde();
        LocalDate hasta = periodos.get(periodos.size() - 1).hasta();

        Map<LocalDate, BigDecimal> totales = totalesPorDia(desde, hasta);
        List<Punto> puntos = periodos.stream().map(p -> new Punto(p.etiqueta(), p.desde(), p.hasta(),
                totales.entrySet().stream()
                        .filter(e -> !e.getKey().isBefore(p.desde()) && !e.getKey().isAfter(p.hasta()))
                        .map(Map.Entry::getValue).reduce(BigDecimal.ZERO, BigDecimal::add)))
                .toList();

        BigDecimal total = puntos.stream().map(Punto::total).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal media = total.divide(BigDecimal.valueOf(puntos.size()), 2, RoundingMode.HALF_UP);
        Punto mejor = puntos.stream().max(Comparator.comparing(Punto::total)).orElseThrow();
        Resumen resumen = new Resumen(total, media,
                mejor.total().signum() > 0 ? mejor.etiqueta() : null, mejor.total());

        LocalDate primera = primeraJornada();
        boolean hayAnteriores = vista != Vista.ANUAL && primera != null && primera.isBefore(desde);
        return new Serie(vista, pasos, puntos, resumen, hayAnteriores);
    }

    /** Detalle de un periodo (jornadas desde-hasta, ambas incluidas): total y unidades por producto. */
    @Transactional(readOnly = true)
    public Detalle detalle(LocalDate desde, LocalDate hasta, String etiqueta) {
        if (hasta.isBefore(desde)) throw new PedidoInvalidoException("La fecha final es anterior a la inicial.");
        if (ChronoUnit.DAYS.between(desde, hasta) > MAX_DIAS_DETALLE) {
            throw new PedidoInvalidoException("El periodo es demasiado largo.");
        }
        Map<String, Integer> unidades = new HashMap<>();
        BigDecimal total = BigDecimal.ZERO;

        jdbc.query("SELECT producto, SUM(unidades) AS u FROM ventas_dia_producto WHERE jornada BETWEEN ? AND ? GROUP BY producto",
                rs -> { unidades.merge(rs.getString("producto"), rs.getInt("u"), Integer::sum); }, desde, hasta);
        BigDecimal guardado = jdbc.queryForObject("SELECT COALESCE(SUM(total), 0) FROM ventas_dia WHERE jornada BETWEEN ? AND ?",
                BigDecimal.class, desde, hasta);
        total = total.add(guardado == null ? BigDecimal.ZERO : guardado);

        LocalDate hoy = horario.jornadaDeHoy();
        if (!hoy.isBefore(desde) && !hoy.isAfter(hasta)) {
            Dia enCurso = jornadaEnCurso();
            total = total.add(enCurso.total());
            enCurso.unidades().forEach((p, u) -> unidades.merge(p, u, Integer::sum));
        }

        List<ProductoVendido> productos = unidades.entrySet().stream()
                .map(e -> new ProductoVendido(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingInt(ProductoVendido::unidades).reversed()
                        .thenComparing(ProductoVendido::producto, OrdenProductos.NOMBRES))
                .toList();
        return new Detalle(desde, hasta, etiqueta, total, productos);
    }

    // =====================================================================================

    /** Total vendido por jornada en [desde, hasta]: lo guardado más, si entra, la jornada en curso. */
    private Map<LocalDate, BigDecimal> totalesPorDia(LocalDate desde, LocalDate hasta) {
        Map<LocalDate, BigDecimal> totales = new HashMap<>();
        jdbc.query("SELECT jornada, total FROM ventas_dia WHERE jornada BETWEEN ? AND ?",
                rs -> { totales.put(rs.getDate("jornada").toLocalDate(), rs.getBigDecimal("total")); }, desde, hasta);
        LocalDate hoy = horario.jornadaDeHoy();
        if (!hoy.isBefore(desde) && !hoy.isAfter(hasta)) totales.put(hoy, jornadaEnCurso().total());
        return totales;
    }

    private Dia jornadaEnCurso() {
        var inicio = horario.inicioJornada();
        List<Pedido> deHoy = pedidos.findEntre(inicio.toOffsetDateTime(), inicio.plusDays(1).toOffsetDateTime());
        return resumir(deHoy).getOrDefault(horario.jornadaDeHoy(), Dia.vacio());
    }

    private LocalDate primeraJornada() {
        LocalDate guardada = jdbc.queryForObject("SELECT MIN(jornada) FROM ventas_dia", LocalDate.class);
        return guardada != null ? guardada : horario.jornadaDeHoy();
    }

    /** Periodos (barras) de una vista, del más antiguo al más reciente, sin importes. */
    private List<Punto> periodos(Vista vista, int atras, LocalDate hoy) {
        List<Punto> lista = new ArrayList<>();
        switch (vista) {
            case DIARIA -> {
                LocalDate ultimo = hoy.minusDays(14L * atras);
                for (int i = 13; i >= 0; i--) {
                    LocalDate d = ultimo.minusDays(i);
                    lista.add(new Punto(etiquetaDia(d, hoy), d, d, BigDecimal.ZERO));
                }
            }
            case SEMANAL -> {
                LocalDate lunes = hoy.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(12L * atras);
                for (int i = 11; i >= 0; i--) {
                    LocalDate ini = lunes.minusWeeks(i);
                    LocalDate fin = ini.plusDays(6);
                    String etiqueta = ini.equals(hoy.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
                            ? "Esta semana" : diaCorto(ini) + "–" + diaCorto(fin);
                    lista.add(new Punto(etiqueta, ini, fin, BigDecimal.ZERO));
                }
            }
            case MENSUAL -> {
                LocalDate mes = hoy.withDayOfMonth(1).minusMonths(12L * atras);
                for (int i = 11; i >= 0; i--) {
                    LocalDate ini = mes.minusMonths(i);
                    String etiqueta = ini.equals(hoy.withDayOfMonth(1)) ? "Este mes"
                            : ini.getMonth().getDisplayName(TextStyle.SHORT, ES).replace(".", "") + " " + ini.getYear();
                    lista.add(new Punto(etiqueta, ini, ini.with(TemporalAdjusters.lastDayOfMonth()), BigDecimal.ZERO));
                }
            }
            case ANUAL -> {
                int primero = Math.min(primeraJornada().getYear(), hoy.getYear());
                for (int y = Math.max(primero, hoy.getYear() - 9); y <= hoy.getYear(); y++) {
                    LocalDate ini = LocalDate.of(y, 1, 1);
                    lista.add(new Punto(y == hoy.getYear() ? "Este año" : String.valueOf(y), ini, LocalDate.of(y, 12, 31), BigDecimal.ZERO));
                }
            }
        }
        return lista;
    }

    private static String etiquetaDia(LocalDate d, LocalDate hoy) {
        long dias = ChronoUnit.DAYS.between(d, hoy);
        if (dias == 0) return "Hoy";
        if (dias == 1) return "Ayer";
        if (dias == 2) return "Anteayer";
        return d.getDayOfWeek().getDisplayName(TextStyle.SHORT, ES).replace(".", "") + " " + diaCorto(d);
    }

    private static String diaCorto(LocalDate d) {
        return d.getDayOfMonth() + " " + d.getMonth().getDisplayName(TextStyle.SHORT, ES).replace(".", "");
    }

    /** Texto de un periodo cualquiera (para el detalle): «6 nov 2026» o «3 nov – 9 nov 2026». */
    public static String textoPeriodo(LocalDate desde, LocalDate hasta) {
        DateTimeFormatter f = DateTimeFormatter.ofPattern("d MMM yyyy", ES);
        return desde.equals(hasta) ? f.format(desde).replace(".", "")
                : (f.format(desde) + " – " + f.format(hasta)).replace(".", "");
    }
}
