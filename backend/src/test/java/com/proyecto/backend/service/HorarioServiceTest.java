package com.proyecto.backend.service;

import com.proyecto.backend.model.Categoria;
import com.proyecto.backend.model.Franja;
import com.proyecto.backend.model.Producto;
import com.proyecto.backend.model.ProductoNoIncluido.Motivo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Horario de venta: las secciones de noche solo se pueden pedir de noche.
 * Test unitario (sin base de datos ni Spring): se le pasa un reloj fijo.
 */
@DisplayName("Horario: franjas de noche, mañana y tarde")
class HorarioServiceTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final String TODOS = "MONDAY,TUESDAY,WEDNESDAY,THURSDAY,FRIDAY,SATURDAY,SUNDAY";

    /** Reloj parado en una fecha y hora de Madrid. */
    private static Clock relojEnMadrid(String fechaHora) {
        Instant instante = LocalDateTime.parse(fechaHora).atZone(MADRID).toInstant();
        return Clock.fixed(instante, ZoneOffset.UTC);
    }

    private static HorarioService horario(String fechaHora, String desde, String hasta) {
        return new HorarioService(relojEnMadrid(fechaHora), "Europe/Madrid", TODOS, desde, hasta, "03:00");
    }

    /** Franja por defecto: de 20:00 hasta el final del día. */
    private static HorarioService horarioPorDefecto(String fechaHora) {
        return horario(fechaHora, "20:00", "00:00");
    }

    @Nested
    @DisplayName("Franja por defecto (20:00 – 00:00)")
    class FranjaPorDefecto {

        @Test
        @DisplayName("a las 19:59 todavía no es de noche")
        void antesDeLas20() {
            assertThat(horarioPorDefecto("2026-11-06T19:59:59").esNoche()).isFalse();
        }

        @Test
        @DisplayName("a las 20:00 en punto ya es de noche")
        void alas20() {
            assertThat(horarioPorDefecto("2026-11-06T20:00:00").esNoche()).isTrue();
        }

        @Test
        @DisplayName("a las 23:59 sigue siendo de noche")
        void antesDeMedianoche() {
            assertThat(horarioPorDefecto("2026-11-06T23:59:59").esNoche()).isTrue();
        }

        @Test
        @DisplayName("a medianoche y de madrugada ya no se venden")
        void medianocheYMadrugada() {
            assertThat(horarioPorDefecto("2026-11-07T00:00:00").esNoche()).isFalse();
            assertThat(horarioPorDefecto("2026-11-07T01:30:00").esNoche()).isFalse();
        }

        @Test
        @DisplayName("a mediodía no es de noche")
        void mediodia() {
            assertThat(horarioPorDefecto("2026-11-06T14:00:00").esNoche()).isFalse();
        }
    }

    @Nested
    @DisplayName("Franja que cruza la medianoche (20:00 – 02:00)")
    class FranjaCruzaMedianoche {

        @Test
        @DisplayName("a la 01:30 es de noche")
        void deMadrugada() {
            assertThat(horario("2026-11-07T01:30:00", "20:00", "02:00").esNoche()).isTrue();
        }

        @Test
        @DisplayName("a las 02:00 termina la franja")
        void finDeFranja() {
            assertThat(horario("2026-11-07T02:00:00", "20:00", "02:00").esNoche()).isFalse();
        }

        @Test
        @DisplayName("a las 21:00 es de noche")
        void porLaNoche() {
            assertThat(horario("2026-11-06T21:00:00", "20:00", "02:00").esNoche()).isTrue();
        }
    }

    @Nested
    @DisplayName("Hora de España (cambio de horario verano/invierno)")
    class ZonaHoraria {

        @Test
        @DisplayName("en invierno (UTC+1) las 19:00 UTC son las 20:00 en Madrid")
        void invierno() {
            Clock reloj = Clock.fixed(Instant.parse("2026-01-15T19:00:00Z"), ZoneOffset.UTC);
            assertThat(new HorarioService(reloj, "Europe/Madrid", TODOS, "20:00", "00:00", "03:00").esNoche()).isTrue();
        }

        @Test
        @DisplayName("en verano (UTC+2) las 18:00 UTC son las 20:00 en Madrid")
        void verano() {
            Clock reloj = Clock.fixed(Instant.parse("2026-07-15T18:00:00Z"), ZoneOffset.UTC);
            assertThat(new HorarioService(reloj, "Europe/Madrid", TODOS, "20:00", "00:00", "03:00").esNoche()).isTrue();
        }

        @Test
        @DisplayName("en verano las 17:59 UTC son las 19:59 en Madrid: aún no")
        void veranoAntes() {
            Clock reloj = Clock.fixed(Instant.parse("2026-07-15T17:59:00Z"), ZoneOffset.UTC);
            assertThat(new HorarioService(reloj, "Europe/Madrid", TODOS, "20:00", "00:00", "03:00").esNoche()).isFalse();
        }
    }

    @Nested
    @DisplayName("¿Se puede pedir este producto ahora?")
    class MotivoNoDisponible {

        private Producto producto(boolean disponible, boolean categoriaSoloNoche) {
            Categoria c = new Categoria();
            c.setSoloNoche(categoriaSoloNoche);
            Producto p = new Producto();
            p.setCategoria(c);
            p.setDisponible(disponible);
            return p;
        }

        @Test
        @DisplayName("un producto disponible se puede pedir a mediodía")
        void normalDeDia() {
            assertThat(horarioPorDefecto("2026-11-06T13:00:00").motivoNoDisponible(producto(true, false))).isNull();
        }

        @Test
        @DisplayName("un producto de noche a mediodía: SOLO_NOCHE")
        void productoNocheDeDia() {
            assertThat(horarioPorDefecto("2026-11-06T13:00:00").motivoNoDisponible(producto(true, true)))
                    .isEqualTo(Motivo.SOLO_NOCHE);
        }

        @Test
        @DisplayName("un producto de noche a las 21:00 se puede pedir")
        void productoNocheDeNoche() {
            assertThat(horarioPorDefecto("2026-11-06T21:00:00").motivoNoDisponible(producto(true, true))).isNull();
        }

        @Test
        @DisplayName("un producto de noche con un ingrediente agotado (Componente 12) no se puede pedir: FALTA_INGREDIENTE")
        void faltaIngrediente() {
            Producto p = producto(true, true);
            p.getIngredientes().add(new com.proyecto.backend.model.Ingrediente("Componente 12", false));
            assertThat(horarioPorDefecto("2026-11-06T21:00:00").motivoNoDisponible(p)).isEqualTo(Motivo.FALTA_INGREDIENTE);
        }

        @Test
        @DisplayName("un producto agotado no se puede pedir ni de noche: AGOTADO")
        void agotadoDeNoche() {
            assertThat(horarioPorDefecto("2026-11-06T21:00:00").motivoNoDisponible(producto(false, true)))
                    .isEqualTo(Motivo.AGOTADO);
        }
    }

    @Nested
    @DisplayName("Franjas de mañana (08:00–14:00) y de tarde (16:00–20:00)")
    class FranjasDeDia {

        private Producto productoDe(Franja franja) {
            Categoria c = new Categoria();
            c.setFranja(franja);
            Producto p = new Producto();
            p.setCategoria(c);
            p.setDisponible(true);
            return p;
        }

        @Test
        @DisplayName("a las 10:00 se vende lo de mañana; lo de tarde, FUERA_DE_HORARIO")
        void porLaManana() {
            HorarioService h = horarioPorDefecto("2026-11-04T10:00:00");
            assertThat(h.motivoNoDisponible(productoDe(Franja.MANANA))).isNull();
            assertThat(h.motivoNoDisponible(productoDe(Franja.TARDE))).isEqualTo(Motivo.FUERA_DE_HORARIO);
        }

        @Test
        @DisplayName("a las 16:00 en punto empieza la tarde y a las 20:00 termina")
        void limitesDeLaTarde() {
            assertThat(horarioPorDefecto("2026-11-04T15:59:59").enFranja(Franja.TARDE)).isFalse();
            assertThat(horarioPorDefecto("2026-11-04T16:00:00").enFranja(Franja.TARDE)).isTrue();
            assertThat(horarioPorDefecto("2026-11-04T19:59:59").enFranja(Franja.TARDE)).isTrue();
            assertThat(horarioPorDefecto("2026-11-04T20:00:00").enFranja(Franja.TARDE)).isFalse();
        }

        @Test
        @DisplayName("una sección sin franja se vende a cualquier hora")
        void sinFranja() {
            assertThat(horarioPorDefecto("2026-11-04T05:00:00").motivoNoDisponible(productoDe(null))).isNull();
        }

        @Test
        @DisplayName("la franja de noche de una sección es la columna solo_noche")
        void nocheEsSoloNoche() {
            Categoria c = new Categoria();
            c.setFranja(Franja.NOCHE);
            assertThat(c.isSoloNoche()).isTrue();
            assertThat(c.getFranja()).isEqualTo(Franja.NOCHE);
        }

        @Test
        @DisplayName("si la mañana o la tarde terminan antes de empezar, la aplicación no arranca")
        void franjaDeDiaNoValida() {
            assertThatThrownBy(() -> new HorarioService(relojEnMadrid("2026-11-04T10:00:00"), "Europe/Madrid", TODOS,
                    "20:00", "03:00", "03:00", "14:00", "08:00", "16:00", "20:00"))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HORARIO_MANANA_DESDE");
            assertThatThrownBy(() -> new HorarioService(relojEnMadrid("2026-11-04T10:00:00"), "Europe/Madrid", TODOS,
                    "20:00", "03:00", "03:00", "08:00", "14:00", "20:00", "20:00"))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HORARIO_TARDE_DESDE");
        }

        @Test
        @DisplayName("texto del horario de cada franja")
        void textos() {
            HorarioService h = horarioPorDefecto("2026-11-04T10:00:00");
            assertThat(h.horarioTexto(Franja.MANANA)).isEqualTo("todos los días, de 08:00 a 14:00");
            assertThat(h.horarioTexto(Franja.TARDE)).isEqualTo("todos los días, de 16:00 a 20:00");
            assertThat(h.horarioTexto(null)).isNull();
        }
    }

    @Test
    @DisplayName("si 'desde' y 'hasta' son iguales, la aplicación no arranca (serían 24 h de noche)")
    void franjaIgualNoValida() {
        assertThatThrownBy(() -> horario("2026-11-06T13:00:00", "20:00", "20:00"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no pueden ser iguales");
    }

    @Nested
    @DisplayName("Jornada de trabajo (de 03:00 a 03:00)")
    class Jornada {

        private ZonedDateTime inicio(String fechaHora) {
            return horarioPorDefecto(fechaHora).inicioJornada();
        }

        @Test
        @DisplayName("a las 13:00 la jornada empezó hoy a las 03:00")
        void deDia() {
            assertThat(inicio("2026-11-06T13:00:00").toLocalDateTime()).isEqualTo(LocalDateTime.parse("2026-11-06T03:00"));
        }

        @Test
        @DisplayName("a las 02:59 sigue siendo la jornada de ayer")
        void deMadrugada() {
            assertThat(inicio("2026-11-07T02:59:00").toLocalDateTime()).isEqualTo(LocalDateTime.parse("2026-11-06T03:00"));
        }

        @Test
        @DisplayName("a las 03:00 en punto empieza la jornada nueva")
        void alasTres() {
            assertThat(inicio("2026-11-07T03:00:00").toLocalDateTime()).isEqualTo(LocalDateTime.parse("2026-11-07T03:00"));
        }

        @Test
        @DisplayName("el día del cambio de hora (25 h) la jornada también termina a las 03:00")
        void cambioDeHora() {
            ZonedDateTime i = inicio("2026-10-25T12:00:00");   // domingo del cambio de hora de octubre
            assertThat(i.plusDays(1).toLocalDateTime()).isEqualTo(LocalDateTime.parse("2026-10-26T03:00"));
        }

        @Test
        @DisplayName("la semana de trabajo empieza el lunes a las 03:00 (el domingo de madrugada es de la semana anterior)")
        void semana() {
            assertThat(horarioPorDefecto("2026-11-11T10:00:00").inicioSemana().toLocalDateTime())
                    .isEqualTo(LocalDateTime.parse("2026-11-09T03:00"));
            assertThat(horarioPorDefecto("2026-11-09T02:30:00").inicioSemana().toLocalDateTime())
                    .isEqualTo(LocalDateTime.parse("2026-11-02T03:00"));
        }
    }

    @Nested
    @DisplayName("Horario por defecto: viernes a domingo de 20:00 a 03:00")
    class FinDeSemana {

        private boolean noche(String fechaHora) {   // 2026-11-06 es viernes
            return new HorarioService(relojEnMadrid(fechaHora), "Europe/Madrid", "FRIDAY,SATURDAY,SUNDAY",
                    "20:00", "03:00", "03:00").esNoche();
        }

        @Test
        @DisplayName("viernes 19:59 no, viernes 20:00 sí")
        void viernes() {
            assertThat(noche("2026-11-06T19:59:00")).isFalse();
            assertThat(noche("2026-11-06T20:00:00")).isTrue();
        }

        @Test
        @DisplayName("la madrugada del sábado (02:59) sigue siendo la noche del viernes; a las 03:00 se cierra")
        void madrugada() {
            assertThat(noche("2026-11-07T02:59:00")).isTrue();
            assertThat(noche("2026-11-07T03:00:00")).isFalse();
        }

        @Test
        @DisplayName("la madrugada del lunes es la noche del domingo; el lunes por la noche no")
        void lunes() {
            assertThat(noche("2026-11-09T01:00:00")).isTrue();
            assertThat(noche("2026-11-09T21:00:00")).isFalse();
        }

        @Test
        @DisplayName("de martes a jueves no hay franja de noche (ni la madrugada del viernes)")
        void entreSemana() {
            assertThat(noche("2026-11-03T21:00:00")).isFalse();
            assertThat(noche("2026-11-05T22:30:00")).isFalse();
            assertThat(noche("2026-11-06T01:00:00")).isFalse();
        }

        @Test
        @DisplayName("texto del horario para la web")
        void texto() {
            HorarioService h = new HorarioService(relojEnMadrid("2026-11-06T12:00:00"), "Europe/Madrid",
                    "FRIDAY,SATURDAY,SUNDAY", "20:00", "03:00", "03:00");
            assertThat(h.horarioNocheTexto()).isEqualTo("viernes a domingo, de 20:00 a 03:00");
            assertThat(h.diasNocheCorto()).isEqualTo("vie–dom");
        }
    }
}
