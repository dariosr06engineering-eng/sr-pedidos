package com.proyecto.backend.web;

import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("API de la carta: GET /api/carta")
class CartaApiTest extends ApiTestBase {

    /** Categorías "solo noche" (las secciones de noche) y el resto, sin depender de su posición. */
    private static final String SOLO_NOCHE = "$.categorias[?(@.soloNoche == true)]";
    private static final String NORMALES = "$.categorias[?(@.franja == null)]";
    private static final String MANANA = "$.categorias[?(@.franja == 'MANANA')]";
    private static final String TARDE = "$.categorias[?(@.franja == 'TARDE')]";

    // Comprueba la carta cargada por las migraciones V2/V4/V15: si se cambia la carta con una
    // migración nueva, hay que actualizar estos números.
    @Test
    @DisplayName("devuelve las 7 categorías en orden, con sus 38 productos y los 14 extras")
    void cartaCompleta() throws Exception {
        pedirCarta()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categorias[*].nombre",
                        contains("Sección 1", "Sección 2", "Sección 3", "Sección 4", "Productos de mañana", "Productos de tarde", "Productos de finde noche")))
                .andExpect(jsonPath("$.categorias[*].productos[*]", hasSize(38)))
                .andExpect(jsonPath("$.extras", hasSize(14)));
    }

    @Test
    @DisplayName("un producto que agrupa otros trae lo que incluye como lista")
    void productoConContenido() throws Exception {
        // La carta de ejemplo no usa «incluye» (todos llevan descripción): se pone aquí
        jdbc.update("UPDATE productos SET incluye = E'1 Producto 10\n1 Producto 21' WHERE id = 1");
        try {
            pedirCarta()
                    .andExpect(jsonPath("$.categorias[0].productos[0].nombre").value("Producto 1"))
                    .andExpect(jsonPath("$.categorias[0].productos[0].incluye", contains("1 Producto 10", "1 Producto 21")))
                    .andExpect(jsonPath("$.categorias[0].productos[0].precioUnitario").value(7.00));
        } finally {
            jdbc.update("UPDATE productos SET incluye = NULL WHERE id = 1");
        }
        pedirCarta()
                .andExpect(jsonPath("$.categorias[0].productos[0].incluye", hasSize(0)))
                .andExpect(jsonPath("$.categorias[0].productos[0].descripcion").value("Descripción de ejemplo."));
    }

    @Test
    @DisplayName("no se guarda en caché (la disponibilidad cambia con la hora)")
    void sinCache() throws Exception {
        pedirCarta().andExpect(header().string("Cache-Control", containsString("no-store")));
    }

    @Test
    @DisplayName("a mediodía las secciones de noche aparecen como SOLO_NOCHE")
    void deDia() throws Exception {
        pedirCarta()
                .andExpect(jsonPath("$.esNoche").value(false))
                .andExpect(jsonPath("$.nocheDesde").value("20:00"))
                .andExpect(jsonPath(SOLO_NOCHE + ".productos[*].disponibleAhora", everyItem(is(false))))
                .andExpect(jsonPath(SOLO_NOCHE + ".productos[*].motivoNoDisponible", everyItem(is("SOLO_NOCHE"))))
                .andExpect(jsonPath(NORMALES + ".productos[*].disponibleAhora", everyItem(is(true))));
    }

    @Test
    @DisplayName("a las 13:00 se vende la sección de mañana y la de tarde aparece como FUERA_DE_HORARIO")
    void franjasAMediodia() throws Exception {
        pedirCarta()
                .andExpect(jsonPath(MANANA + ".enHorario", contains(true)))
                .andExpect(jsonPath(MANANA + ".horario", contains("todos los días, de 08:00 a 14:00")))
                .andExpect(jsonPath(MANANA + ".productos[*].disponibleAhora", everyItem(is(true))))
                .andExpect(jsonPath(TARDE + ".enHorario", contains(false)))
                .andExpect(jsonPath(TARDE + ".horario", contains("todos los días, de 16:00 a 20:00")))
                .andExpect(jsonPath(TARDE + ".productos[*].disponibleAhora", everyItem(is(false))))
                .andExpect(jsonPath(TARDE + ".productos[*].motivoNoDisponible", everyItem(is("FUERA_DE_HORARIO"))));
    }

    @Test
    @DisplayName("a las 17:00 se vende la sección de tarde y la de mañana ya no")
    void franjasPorLaTarde() throws Exception {
        reloj.ponerHoraMadrid("2026-11-04T17:00:00");
        pedirCarta()
                .andExpect(jsonPath(TARDE + ".productos[*].disponibleAhora", everyItem(is(true))))
                .andExpect(jsonPath(MANANA + ".productos[*].motivoNoDisponible", everyItem(is("FUERA_DE_HORARIO"))));
    }

    @Test
    @DisplayName("la franja de mañana empieza a las 08:00 en punto y termina a las 14:00")
    void limitesDeLaManana() throws Exception {
        reloj.ponerHoraMadrid("2026-11-04T07:59:59");
        pedirCarta().andExpect(jsonPath(MANANA + ".productos[*].disponibleAhora", everyItem(is(false))));
        reloj.ponerHoraMadrid("2026-11-04T08:00:00");
        pedirCarta().andExpect(jsonPath(MANANA + ".productos[*].disponibleAhora", everyItem(is(true))));
        reloj.ponerHoraMadrid("2026-11-04T14:00:00");
        pedirCarta().andExpect(jsonPath(MANANA + ".productos[*].disponibleAhora", everyItem(is(false))));
    }

    @Test
    @DisplayName("a las 21:00 las secciones de noche están disponibles")
    void deNoche() throws Exception {
        reloj.ponerHoraMadrid("2026-11-06T21:00:00");
        pedirCarta()
                .andExpect(jsonPath("$.esNoche").value(true))
                .andExpect(jsonPath(SOLO_NOCHE + ".productos[*].disponibleAhora", everyItem(is(true))));
    }

    @Test
    @DisplayName("un producto marcado como no disponible aparece como AGOTADO")
    void agotado() throws Exception {
        jdbc.update("UPDATE productos SET disponible = FALSE WHERE id = ?", PRODUCTO_62);
        pedirCarta()
                .andExpect(jsonPath("$.categorias[*].productos[?(@.id == 62)].disponibleAhora", contains(false)))
                .andExpect(jsonPath("$.categorias[*].productos[?(@.id == 62)].motivoNoDisponible", contains("AGOTADO")));
    }
}
