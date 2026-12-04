package com.proyecto.backend.web;

import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Si se agota un componente (p. ej. el Componente 12), no se puede pedir nada que lo lleve. */
@DisplayName("Panel: agotar un ingrediente")
class IngredientesTest extends ApiTestBase {

    private static final int PRODUCTO_38 = 38, PRODUCTO_40 = 40, PRODUCTO_51 = 51;   // llevan el Componente 12 (V7)

    private int idComponente12() {
        return jdbc.queryForObject("SELECT id FROM ingredientes WHERE nombre = 'Componente 12'", Integer.class);
    }

    private void componente12(MockHttpSession s, boolean disponible) throws Exception {
        mvc.perform(put("/api/panel/ingredientes/" + idComponente12() + "/disponible").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"disponible\":" + disponible + "}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("el panel lista los ingredientes con los productos que los llevan")
    void lista() throws Exception {
        mvc.perform(get("/api/panel/ingredientes").session(iniciarSesion()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.nombre == 'Componente 12')].productos[*]",
                        containsInAnyOrder("Producto 38", "Producto 40", "Producto 51")));
    }

    @Test
    @DisplayName("sin Componente 12: Producto 38, Producto 40 y Producto 51 no se pueden pedir; el resto sí")
    void sinComponente12() throws Exception {
        componente12(iniciarSesion(), false);
        reloj.ponerHoraMadrid("2026-11-06T21:00:00");

        pedirCarta()
                .andExpect(jsonPath("$.categorias[*].productos[?(@.id == " + PRODUCTO_40 + ")].motivoNoDisponible",
                        contains("FALTA_INGREDIENTE")))
                .andExpect(jsonPath("$.categorias[*].productos[?(@.id == " + PRODUCTO_51 + ")].ingredientesAgotados[*]",
                        contains("Componente 12")))
                .andExpect(jsonPath("$.categorias[*].productos[?(@.id == " + PRODUCTO_31 + ")].disponibleAhora",
                        contains(true)));

        enviarPedido(nuevaClave(), pedido(PRODUCTO_38, 1, PRODUCTO_31, 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(6.50))
                .andExpect(jsonPath("$.productosNoIncluidos[0].nombre").value("Producto 38"))
                .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("FALTA_INGREDIENTE"));
    }

    @Test
    @DisplayName("al volver a activar el Componente 12 se puede pedir otra vez")
    void vuelveElComponente12() throws Exception {
        MockHttpSession s = iniciarSesion();
        componente12(s, false);
        componente12(s, true);
        reloj.ponerHoraMadrid("2026-11-06T21:00:00");
        pedirCarta().andExpect(jsonPath("$.categorias[*].productos[?(@.id == " + PRODUCTO_40 + ")].disponibleAhora",
                contains(true)));
    }

    @Test
    @DisplayName("ingrediente inexistente: 404; sin sesión: 401")
    void erroresYAcceso() throws Exception {
        mvc.perform(put("/api/panel/ingredientes/9999/disponible").session(iniciarSesion()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"disponible\":false}"))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/panel/ingredientes/" + idComponente12() + "/disponible").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"disponible\":false}"))
                .andExpect(status().isUnauthorized());
    }
}
