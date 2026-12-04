package com.proyecto.backend.web;

import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Activar o agotar toda una sección de la carta desde el panel. */
@DisplayName("Panel: activar o agotar una sección entera")
class SeccionesPanelTest extends ApiTestBase {

    private static final int SECCION_NOCHE = 4;   // «Productos de finde noche» (solo noche)

    private void seccion(MockHttpSession s, int id, boolean disponible) throws Exception {
        mvc.perform(put("/api/panel/categorias/" + id + "/disponible").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"disponible\":" + disponible + "}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("agotar la sección de noche marca todos sus productos, no toca los demás y no se cobran de noche")
    void agotarSeccion() throws Exception {
        MockHttpSession s = iniciarSesion();
        reloj.ponerHoraMadrid("2026-11-06T21:00:00");

        seccion(s, SECCION_NOCHE, false);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM productos WHERE categoria_id = 4 AND disponible", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM productos WHERE categoria_id <> 4 AND NOT disponible", Integer.class)).isZero();
        pedirCarta().andExpect(jsonPath("$.categorias[?(@.id == 4)].productos[*].motivoNoDisponible", everyItem(is("AGOTADO"))));
        enviarPedido(nuevaClave(), pedido(PRODUCTO_31, 1, PRODUCTO_62, 1))
                .andExpect(jsonPath("$.total").value(1.00))
                .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("AGOTADO"));
    }

    @Test
    @DisplayName("volver a activar la sección la deja disponible otra vez")
    void activarSeccion() throws Exception {
        MockHttpSession s = iniciarSesion();
        seccion(s, SECCION_NOCHE, false);
        seccion(s, SECCION_NOCHE, true);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM productos WHERE NOT disponible", Integer.class)).isZero();
    }

    @Test
    @DisplayName("sección inexistente: 404; sin sesión: 401")
    void erroresYAcceso() throws Exception {
        MockHttpSession s = iniciarSesion();
        mvc.perform(put("/api/panel/categorias/999/disponible").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"disponible\":false}"))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/panel/categorias/" + SECCION_NOCHE + "/disponible").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"disponible\":false}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("un miércoles a mediodía, activar la sección de noche los pone a la venta sin aviso hasta las 03:00")
    void abrirFueraDeHorario() throws Exception {
        MockHttpSession s = iniciarSesion();
        reloj.ponerHoraMadrid("2026-11-04T13:00:00");    // miércoles: fuera del horario vie-dom
        pedirCarta().andExpect(jsonPath("$.categorias[?(@.id == 4)].productos[*].motivoNoDisponible", everyItem(is("SOLO_NOCHE"))));

        seccion(s, SECCION_NOCHE, true);

        pedirCarta()
                .andExpect(jsonPath("$.categorias[?(@.id == 4)].abiertaFueraDeHorario", contains(true)))
                .andExpect(jsonPath("$.categorias[?(@.id == 4)].productos[*].disponibleAhora", everyItem(is(true))))
                .andExpect(jsonPath("$.categorias[?(@.id == 8)].productos[*].motivoNoDisponible", everyItem(is("FUERA_DE_HORARIO"))));
        enviarPedido(nuevaClave(), pedido(PRODUCTO_31, 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(6.50));

        reloj.ponerHoraMadrid("2026-11-05T03:05:00");    // termina la jornada: vuelve al horario
        pedirCarta().andExpect(jsonPath("$.categorias[?(@.id == 4)].productos[*].motivoNoDisponible", everyItem(is("SOLO_NOCHE"))));
    }

    @Test
    @DisplayName("a mediodía, activar la sección de tarde la pone a la venta hasta el final de la jornada")
    void abrirTardeAMano() throws Exception {
        MockHttpSession s = iniciarSesion();
        pedirCarta().andExpect(jsonPath("$.categorias[?(@.id == 8)].productos[*].motivoNoDisponible", everyItem(is("FUERA_DE_HORARIO"))));

        seccion(s, 8, true);

        pedirCarta()
                .andExpect(jsonPath("$.categorias[?(@.id == 8)].abiertaFueraDeHorario", contains(true)))
                .andExpect(jsonPath("$.categorias[?(@.id == 8)].productos[*].disponibleAhora", everyItem(is(true))));
        mvc.perform(get("/api/panel/productos").session(s))
                .andExpect(jsonPath("$[?(@.id == 80)].franja", contains("TARDE")))
                .andExpect(jsonPath("$[?(@.id == 80)].seccionAbiertaHasta", everyItem(notNullValue())));
        enviarPedido(nuevaClave(), pedido(80, 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3.50));
    }

    @Test
    @DisplayName("\"Volver al horario\" y \"Agotar todo\" cierran una sección abierta a mano")
    void cerrarAperturaManual() throws Exception {
        MockHttpSession s = iniciarSesion();
        reloj.ponerHoraMadrid("2026-11-04T13:00:00");
        seccion(s, SECCION_NOCHE, true);
        mvc.perform(put("/api/panel/categorias/" + SECCION_NOCHE + "/horario").session(s).with(csrf()))
                .andExpect(status().isOk());
        pedirCarta().andExpect(jsonPath("$.categorias[?(@.id == 4)].abiertaFueraDeHorario", contains(false)));

        seccion(s, SECCION_NOCHE, true);
        seccion(s, SECCION_NOCHE, false);
        assertThat(jdbc.queryForObject("SELECT abierta_hasta FROM categorias WHERE id = 4", Object.class)).isNull();
    }

    @Test
    @DisplayName("activar la sección de noche en su horario (viernes noche) no deja ninguna apertura manual")
    void activarEnHorario() throws Exception {
        MockHttpSession s = iniciarSesion();
        reloj.ponerHoraMadrid("2026-11-06T21:00:00");
        seccion(s, SECCION_NOCHE, true);
        assertThat(jdbc.queryForObject("SELECT abierta_hasta FROM categorias WHERE id = 4", Object.class)).isNull();
    }
}
