package com.proyecto.backend.service;

import com.proyecto.backend.model.DetallePedido;
import com.proyecto.backend.model.Pago;
import com.proyecto.backend.model.Pedido;
import com.proyecto.backend.model.enums.OrigenPedido;
import com.proyecto.backend.repository.PagoRepository;
import com.proyecto.backend.repository.PedidoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.TreeMap;

/**
 * INFORME SEMANAL y vaciado de pedidos.
 *
 * Cada lunes (ver InformeSemanalTarea) se escribe en app.informes.carpeta un archivo
 * "INFORME SEMANAL desde AAAA-MM-DD hasta AAAA-MM-DD.csv" (se abre con Excel) con todos los
 * pedidos de las semanas ya terminadas, y después se BORRAN de la base de datos esos pedidos,
 * con sus líneas, pagos y tickets.
 *
 * - El informe NO incluye nombre, email ni teléfono de los clientes: así sus datos personales
 *   desaparecen cada semana y el informe solo guarda las ventas.
 * - Primero se escribe el archivo; solo si se ha guardado bien se borran los pedidos. Si el
 *   borrado falla, se elimina el archivo (los pedidos irán en el siguiente informe, una sola vez).
 * - La numeración de pedidos (P-000123) NO se reinicia: los números nunca se repiten.
 * - Si el servidor estaba apagado el lunes, el informe se hace al arrancar e incluye todo lo
 *   pendiente.
 */
@Service
public class InformeSemanalService {

    private static final Logger log = LoggerFactory.getLogger(InformeSemanalService.class);
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter ARCHIVO = DateTimeFormatter.ISO_LOCAL_DATE;

    private final PedidoRepository pedidos;
    private final PagoRepository pagos;
    private final HorarioService horario;
    private final TransactionTemplate tx;
    private final VentasService ventas;
    private final Path carpeta;

    public InformeSemanalService(PedidoRepository pedidos, PagoRepository pagos, HorarioService horario,
                                 TransactionTemplate tx, VentasService ventas,
                                 @Value("${app.informes.carpeta:../informes}") String carpeta) {
        this.ventas = ventas;
        this.pedidos = pedidos;
        this.pagos = pagos;
        this.horario = horario;
        this.tx = tx;
        this.carpeta = Path.of(carpeta).toAbsolutePath().normalize();
    }

    /**
     * Genera el informe de todo lo anterior al comienzo de esta semana (lunes, fin de jornada)
     * y vacía esos pedidos. Devuelve el archivo creado, o vacío si no había pedidos.
     */
    public synchronized Optional<Path> generarYVaciar() throws IOException {
        // Antes de borrar los pedidos, las estadísticas de ventas guardan su resumen (sin datos personales)
        ventas.cerrarJornadas();
        ZonedDateTime corte = horario.inicioSemana();
        OffsetDateTime hasta = corte.toOffsetDateTime();

        List<Pedido> lista = tx.execute(s -> pedidos.findAnteriores(hasta));
        if (lista == null || lista.isEmpty()) return Optional.empty();

        ZonedDateTime primero = lista.get(0).getFechaPedido().atZoneSameInstant(horario.getZona());
        // Fecha de la jornada del primer pedido (un pedido de las 00:30 es de la jornada anterior)
        ZonedDateTime desde = primero.isBefore(primero.with(corte.toLocalTime()))
                ? primero.minusDays(1).with(corte.toLocalTime()) : primero.with(corte.toLocalTime());
        String nombre = "INFORME SEMANAL desde " + desde.format(ARCHIVO)
                + " hasta " + corte.minusDays(1).format(ARCHIVO) + ".csv";

        // Con qué se pagó cada pedido (los pedidos del panel no recogidos no tienen pago: no se cobraron)
        List<UUID> ids = lista.stream().map(Pedido::getId).toList();
        Map<UUID, String> metodos = tx.execute(s -> pagos.findByPedido_IdIn(ids).stream()
                .collect(Collectors.toMap(pg -> pg.getPedido().getId(), Pago::getMetodoPago, (a, b) -> a)));

        Path archivo = escribir(nombre, lista, metodos == null ? Map.of() : metodos, desde, corte);

        int[] borrados = new int[1];
        try {
            tx.executeWithoutResult(s -> {
                pedidos.borrarPagosAnteriores(hasta);
                borrados[0] = pedidos.borrarAnteriores(hasta);
            });
        } catch (RuntimeException e) {
            // Si no se han podido borrar los pedidos, se quita también el archivo: así el siguiente
            // informe (que los volverá a incluir) no los cuenta en dos archivos distintos.
            Files.deleteIfExists(archivo);
            throw e;
        }
        log.info("Informe semanal guardado en {}. Pedidos borrados de la base de datos: {}.", archivo, borrados[0]);
        return Optional.of(archivo);
    }

    private Path escribir(String nombre, List<Pedido> lista, Map<UUID, String> metodos,
                          ZonedDateTime desde, ZonedDateTime hasta) throws IOException {
        StringBuilder csv = new StringBuilder("﻿");   // BOM: Excel lo abre con tildes y € correctos
        // Vendido = cobrado (con pago). Los pedidos del panel que no se recogieron no cuentan como venta.
        List<Pedido> cobrados = lista.stream().filter(p -> metodos.containsKey(p.getId())).toList();
        List<Pedido> sinCobrar = lista.stream().filter(p -> !metodos.containsKey(p.getId())).toList();
        BigDecimal total = cobrados.stream().map(Pedido::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add);

        fila(csv, "INFORME SEMANAL", "Pedidos SR");
        fila(csv, "Desde", desde.format(DIA) + " " + desde.format(HORA));
        fila(csv, "Hasta", hasta.format(DIA) + " " + hasta.format(HORA));
        fila(csv, "Pedidos", String.valueOf(cobrados.size()));
        fila(csv, "Total vendido (IVA incl.)", euros(total));
        // Desglose por forma de pago (web: tarjeta, Bizum…; mostrador: efectivo o tarjeta)
        Map<String, BigDecimal> porMetodo = new TreeMap<>();
        cobrados.forEach(p -> porMetodo.merge(nombreMetodo(metodos.get(p.getId())), p.getTotal(), BigDecimal::add));
        porMetodo.forEach((metodo, importe) -> fila(csv, "Cobrado con " + metodo, euros(importe)));
        if (!sinCobrar.isEmpty()) {
            fila(csv, "Pedidos del panel sin cobrar (no recogidos)", String.valueOf(sinCobrar.size()),
                    euros(sinCobrar.stream().map(Pedido::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add)));
        }
        csv.append("\r\n");

        // Resumen por producto (unidades e importe vendidos)
        Map<String, BigDecimal[]> porProducto = new TreeMap<>();
        for (Pedido p : cobrados) {
            for (DetallePedido d : p.getDetalles()) {
                BigDecimal[] acum = porProducto.computeIfAbsent(d.getNombreProductoHistorico(),
                        k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
                acum[0] = acum[0].add(BigDecimal.valueOf(d.getCantidad()));
                acum[1] = acum[1].add(d.getSubtotal());
            }
        }
        fila(csv, "RESUMEN POR PRODUCTO", "Unidades", "Importe");
        porProducto.forEach((producto, acum) -> fila(csv, producto, acum[0].toPlainString(), euros(acum[1])));
        csv.append("\r\n");

        // Detalle: una fila por línea de pedido
        fila(csv, "Nº pedido", "Fecha", "Hora", "Estado", "Producto", "Cantidad", "Precio unitario", "Importe", "Total del pedido",
                "Origen", "Pago");
        for (Pedido p : lista) {
            ZonedDateTime f = p.getFechaPedido().atZoneSameInstant(horario.getZona());
            for (DetallePedido d : p.getDetalles()) {
                fila(csv, p.getNumeroPedido(), f.format(DIA), f.format(HORA), p.getEstado().name(),
                        d.getNombreProductoHistorico(), String.valueOf(d.getCantidad()),
                        euros(d.getPrecioUnitarioHistorico()), euros(d.getSubtotal()), euros(p.getTotal()),
                        nombreOrigen(p.getOrigen()),
                        metodos.containsKey(p.getId()) ? nombreMetodo(metodos.get(p.getId())) : "Sin cobrar");
            }
        }

        Files.createDirectories(carpeta);
        Path destino = carpeta.resolve(nombre);
        Path temporal = carpeta.resolve(nombre + ".tmp");
        Files.writeString(temporal, csv, StandardCharsets.UTF_8);
        Files.move(temporal, destino, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        return destino;
    }

    private static void fila(StringBuilder csv, String... celdas) {
        for (int i = 0; i < celdas.length; i++) {
            if (i > 0) csv.append(';');
            String c = celdas[i] == null ? "" : celdas[i];
            // Evita que Excel interprete como fórmula un texto que empiece por = + - @
            if (!c.isEmpty() && "=+-@".indexOf(c.charAt(0)) >= 0) c = "'" + c;
            csv.append('"').append(c.replace("\"", "\"\"")).append('"');
        }
        csv.append("\r\n");
    }

    private static String nombreOrigen(OrigenPedido o) {
        return switch (o) {
            case ONLINE -> "Web";
            case TELEFONO -> "Teléfono";
            case LOCAL -> "Local";
        };
    }

    private static String nombreMetodo(String metodo) {
        if (metodo == null) return "Desconocido";
        return switch (metodo) {
            case "TARJETA" -> "Tarjeta (web)";
            case "APPLE_PAY" -> "Apple Pay (web)";
            case "GOOGLE_PAY" -> "Google Pay (web)";
            case "BIZUM" -> "Bizum (web)";
            case "LINK" -> "Link (web)";
            case "EFECTIVO" -> "Efectivo (local)";
            case "TARJETA_LOCAL" -> "Tarjeta (local)";
            default -> metodo;
        };
    }

    private static String euros(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',') + " €";
    }
}
