package com.proyecto.backend.web;

import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Antes estaban en PendientesTest; ya están implementados. */
@DisplayName("Cabeceras de seguridad y alérgenos")
class SeguridadYAlergenosTest extends ApiTestBase {

    @Test
    @DisplayName("las respuestas incluyen las cabeceras de seguridad")
    void cabecerasDeSeguridad() throws Exception {
        pedirCarta()
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")));
    }

    @Test
    @DisplayName("cada producto de la carta informa de sus alérgenos (lista, puede estar vacía)")
    void cadaProductoTieneAlergenos() throws Exception {
        // La carta de ejemplo no lleva alérgenos (son opcionales, para negocios de comida): se ponen aquí
        jdbc.update("UPDATE productos SET alergenos = '[\"GLUTEN\", \"HUEVO\", \"LACTEOS\"]' WHERE id = 23");
        try {
            pedirCarta()
                    .andExpect(jsonPath("$.categorias[*].productos[*].alergenos", everyItem(notNullValue())))
                    .andExpect(jsonPath("$.categorias[*].productos[*].alergenos", hasSize(38)))
                    .andExpect(jsonPath("$.categorias[*].productos[?(@.id == 23)].alergenos[*]",
                            containsInAnyOrder("GLUTEN", "HUEVO", "LACTEOS")))
                    .andExpect(jsonPath("$.categorias[*].productos[?(@.id == 10)].alergenos[*]", empty()));
        } finally {
            jdbc.update("UPDATE productos SET alergenos = '[]' WHERE id = 23");
        }
    }

    @Test
    @DisplayName("mientras el negocio no los confirme, se marcan como provisionales")
    void alergenosProvisionales() throws Exception {
        pedirCarta().andExpect(jsonPath("$.categorias[*].productos[*].alergenosConfirmados", everyItem(is(false))));
    }
}
