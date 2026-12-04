package com.proyecto.backend.service;

import com.proyecto.backend.model.Categoria;
import com.proyecto.backend.model.Franja;
import com.proyecto.backend.model.Producto;
import com.proyecto.backend.model.ProductoNoIncluido.Motivo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Horario de venta y jornada de trabajo, en hora de España peninsular.
 *
 * - Franja de noche: los productos de categorías "solo noche" (en la carta de ejemplo, «Productos de finde noche») solo
 *   se pueden pedir los días app.horario.noche.dias (por defecto viernes, sábado y domingo)
 *   entre app.horario.noche.desde y hasta (por defecto 20:00 → 03:00 del día siguiente). Si
 *   `hasta` es menor que `desde`, la franja cruza la medianoche y cuenta como del día en que
 *   empieza (el sábado a las 01:00 es la noche del viernes). `desde` y `hasta` no pueden ser iguales.
 * - Franjas de mañana y de tarde: los productos de categorías con franja MANANA o TARDE solo se
 *   pueden pedir, todos los días, entre app.horario.manana.desde y hasta (por defecto 08:00–14:00)
 *   o entre app.horario.tarde.desde y hasta (por defecto 16:00–20:00). No cruzan la medianoche.
 * - Apertura manual: desde el panel una sección con franja se puede abrir fuera de horario hasta
 *   el final de la jornada (Categoria.abiertaHasta).
 * - Jornada: va de app.horario.fin-jornada (por defecto 03:00) a la misma hora del día
 *   siguiente. Un pedido de las 00:30 cuenta como de la jornada anterior.
 */
@Service
public class HorarioService {

    private static final Locale ES = Locale.forLanguageTag("es-ES");

    private final Clock clock;
    private final ZoneId zona;
    private final Set<DayOfWeek> diasNoche;
    private final LocalTime nocheDesde;
    private final LocalTime nocheHasta;
    private final LocalTime finJornada;
    private final LocalTime mananaDesde;
    private final LocalTime mananaHasta;
    private final LocalTime tardeDesde;
    private final LocalTime tardeHasta;

    /** Con las franjas de mañana y de tarde por defecto (08:00–14:00 y 16:00–20:00). */
    public HorarioService(Clock clock, String zona, String dias, String desde, String hasta, String finJornada) {
        this(clock, zona, dias, desde, hasta, finJornada, "08:00", "14:00", "16:00", "20:00");
    }

    @Autowired
    public HorarioService(Clock clock,
                          @Value("${app.horario.zona:Europe/Madrid}") String zona,
                          @Value("${app.horario.noche.dias:FRIDAY,SATURDAY,SUNDAY}") String dias,
                          @Value("${app.horario.noche.desde:20:00}") String desde,
                          @Value("${app.horario.noche.hasta:03:00}") String hasta,
                          @Value("${app.horario.fin-jornada:03:00}") String finJornada,
                          @Value("${app.horario.manana.desde:08:00}") String mananaDesde,
                          @Value("${app.horario.manana.hasta:14:00}") String mananaHasta,
                          @Value("${app.horario.tarde.desde:16:00}") String tardeDesde,
                          @Value("${app.horario.tarde.hasta:20:00}") String tardeHasta) {
        this.clock = clock;
        this.zona = ZoneId.of(zona);
        this.diasNoche = EnumSet.noneOf(DayOfWeek.class);
        Arrays.stream(dias.split(",")).map(String::trim).filter(d -> !d.isEmpty())
                .forEach(d -> diasNoche.add(DayOfWeek.valueOf(d.toUpperCase(Locale.ROOT))));
        if (diasNoche.isEmpty()) {
            throw new IllegalArgumentException("HORARIO_NOCHE_DIAS no puede estar vacío (p. ej. FRIDAY,SATURDAY,SUNDAY).");
        }
        this.nocheDesde = LocalTime.parse(desde);
        this.nocheHasta = LocalTime.parse(hasta);
        this.finJornada = LocalTime.parse(finJornada);
        if (nocheDesde.equals(nocheHasta)) {
            throw new IllegalArgumentException("HORARIO_NOCHE_DESDE y HORARIO_NOCHE_HASTA no pueden ser iguales ("
                    + desde + "): la franja de noche quedaría abierta las 24 horas.");
        }
        this.mananaDesde = LocalTime.parse(mananaDesde);
        this.mananaHasta = LocalTime.parse(mananaHasta);
        this.tardeDesde = LocalTime.parse(tardeDesde);
        this.tardeHasta = LocalTime.parse(tardeHasta);
        if (!this.mananaDesde.isBefore(this.mananaHasta)) {
            throw new IllegalArgumentException("HORARIO_MANANA_DESDE (" + mananaDesde
                    + ") tiene que ser anterior a HORARIO_MANANA_HASTA (" + mananaHasta + ").");
        }
        if (!this.tardeDesde.isBefore(this.tardeHasta)) {
            throw new IllegalArgumentException("HORARIO_TARDE_DESDE (" + tardeDesde
                    + ") tiene que ser anterior a HORARIO_TARDE_HASTA (" + tardeHasta + ").");
        }
    }

    public ZonedDateTime ahora() {
        return ZonedDateTime.now(clock.withZone(zona));
    }

    public ZoneId getZona() { return zona; }

    /** ¿Estamos ahora dentro de la franja de noche de algún día de venta? */
    public boolean esNoche() {
        ZonedDateTime a = ahora();
        LocalTime t = a.toLocalTime();
        DayOfWeek dia = a.getDayOfWeek();
        if (nocheDesde.isBefore(nocheHasta)) {
            return diasNoche.contains(dia) && !t.isBefore(nocheDesde) && t.isBefore(nocheHasta);
        }
        if (!t.isBefore(nocheDesde)) return diasNoche.contains(dia);                 // p. ej. viernes 22:00
        return t.isBefore(nocheHasta) && diasNoche.contains(dia.minus(1));            // p. ej. sábado 01:00
    }

    /** ¿Estamos ahora dentro de una franja? (mañana y tarde: todos los días, sin cruzar la medianoche) */
    public boolean enFranja(Franja franja) {
        if (franja == null) return true;
        LocalTime t = ahora().toLocalTime();
        return switch (franja) {
            case NOCHE -> esNoche();
            case MANANA -> !t.isBefore(mananaDesde) && t.isBefore(mananaHasta);
            case TARDE -> !t.isBefore(tardeDesde) && t.isBefore(tardeHasta);
        };
    }

    /** ¿Es ahora el horario de esta sección? (siempre true si no tiene franja) */
    public boolean enHorario(Categoria c) {
        return enFranja(c.getFranja());
    }

    /** ¿Se pueden pedir ahora los productos de esta sección? (en su horario o abierta a mano) */
    public boolean seccionAbierta(Categoria c) {
        return enHorario(c) || abiertaFueraDeHorario(c);
    }

    /** Sección con franja abierta a mano desde el panel y todavía dentro de su plazo. */
    public boolean abiertaFueraDeHorario(Categoria c) {
        return c.tieneHorario() && c.getAbiertaHasta() != null && c.getAbiertaHasta().toInstant().isAfter(ahora().toInstant());
    }

    /** Producto de una sección con franja encendido a mano desde el panel y todavía dentro de su plazo. */
    public boolean productoAbiertoAMano(Producto p) {
        return p.getCategoria().tieneHorario() && p.getAbiertoHasta() != null
                && p.getAbiertoHasta().toInstant().isAfter(ahora().toInstant());
    }

    /** ¿Está cerrado ahora solo por su horario? (fuera de su franja y sin abrir a mano) */
    public boolean cerradoPorHorario(Producto p) {
        return !seccionAbierta(p.getCategoria()) && !productoAbiertoAMano(p);
    }

    /** Horario de la franja de una sección: "todos los días, de 08:00 a 14:00", o null si no tiene. */
    public String horarioTexto(Franja franja) {
        if (franja == null) return null;
        return switch (franja) {
            case NOCHE -> horarioNocheTexto();
            case MANANA -> "todos los días, de " + mananaDesde + " a " + mananaHasta;
            case TARDE -> "todos los días, de " + tardeDesde + " a " + tardeHasta;
        };
    }

    public LocalTime getNocheDesde() { return nocheDesde; }
    public LocalTime getNocheHasta() { return nocheHasta; }

    /** Días de la franja de noche, abreviados: "vie–dom" o "lun/mié". */
    public String diasNocheCorto() {
        List<String> n = diasNoche.stream().map(d -> d.getDisplayName(TextStyle.FULL, ES).substring(0, 3)).toList();
        return consecutivos() ? n.get(0) + (n.size() > 1 ? "–" + n.get(n.size() - 1) : "") : String.join("/", n);
    }

    /** Horario completo de la franja de noche: "viernes a domingo, de 20:00 a 03:00". */
    public String horarioNocheTexto() {
        List<String> n = diasNoche.stream().map(d -> d.getDisplayName(TextStyle.FULL, ES)).toList();
        String dias;
        if (n.size() == 7) dias = "todos los días";
        else if (n.size() == 1) dias = n.get(0);
        else if (consecutivos()) dias = n.get(0) + " a " + n.get(n.size() - 1);
        else dias = String.join(", ", n.subList(0, n.size() - 1)) + " y " + n.get(n.size() - 1);
        return dias + ", de " + nocheDesde + " a " + nocheHasta;
    }

    private boolean consecutivos() {
        List<DayOfWeek> d = List.copyOf(diasNoche);
        for (int i = 1; i < d.size(); i++) {
            if (d.get(i).getValue() != d.get(i - 1).getValue() + 1) return false;
        }
        return true;
    }

    /** Comienzo de la jornada en curso (p. ej. hoy a las 03:00, o ayer a las 03:00 si son las 01:00). */
    public ZonedDateTime inicioJornada() {
        ZonedDateTime ahora = ahora();
        ZonedDateTime inicio = ZonedDateTime.of(ahora.toLocalDate(), finJornada, zona);
        return ahora.isBefore(inicio) ? inicio.minusDays(1) : inicio;
    }

    /** Día de la jornada a la que pertenece un instante (un pedido del sábado a las 01:00 es del viernes). */
    public java.time.LocalDate jornadaDe(java.time.OffsetDateTime instante) {
        ZonedDateTime z = instante.atZoneSameInstant(zona);
        return z.toLocalTime().isBefore(finJornada) ? z.toLocalDate().minusDays(1) : z.toLocalDate();
    }

    /** Día de la jornada en curso. */
    public java.time.LocalDate jornadaDeHoy() {
        return inicioJornada().toLocalDate();
    }

    /** Comienzo (a la hora de fin de jornada) de la jornada de un día. */
    public ZonedDateTime inicioDeJornada(java.time.LocalDate jornada) {
        return ZonedDateTime.of(jornada, finJornada, zona);
    }

    /** Final de la jornada en curso (la próxima vez que den las 03:00). */
    public ZonedDateTime finJornada() {
        return inicioJornada().plusDays(1);
    }

    /** Comienzo de la semana de trabajo en curso: el lunes de esta semana a la hora de fin de jornada. */
    public ZonedDateTime inicioSemana() {
        ZonedDateTime jornada = inicioJornada();
        return jornada.minusDays(jornada.getDayOfWeek().getValue() - 1L);
    }

    /**
     * Motivo por el que el producto no se puede pedir ahora mismo, o null si se puede.
     * Un producto de una sección desactivada (categorias.activa = false) cuenta como agotado:
     * la sección no sale en la carta y tampoco se puede pedir llamando a la API.
     */
    public Motivo motivoNoDisponible(Producto p) {
        if (!p.isDisponible() || !p.getCategoria().isActiva()) return Motivo.AGOTADO;
        if (!p.getIngredientesAgotados().isEmpty()) return Motivo.FALTA_INGREDIENTE;
        if (cerradoPorHorario(p)) {
            return p.getCategoria().getFranja() == Franja.NOCHE ? Motivo.SOLO_NOCHE : Motivo.FUERA_DE_HORARIO;
        }
        return null;
    }
}
