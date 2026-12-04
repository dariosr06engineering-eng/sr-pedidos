package com.proyecto.backend.web;

import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Al arrancar a las 15:00 los productos de noche salen apagados (fuera de horario), pero si el personal
 * enciende uno en el panel se puede pedir al momento, hasta las 03:00.
 */
@DisplayName("Panel: encender un producto de noche fuera de horario")
class ProductoFueraDeHorarioTest extends ApiTestBase {

    private static final String MIERCOLES_15H = "2026-11-04T15:00:00";
    private static final int PRODUCTO_35 = 35;

    private ResultActions encender(MockHttpSession s, int id, boolean encendido) throws Exception {
        return mvc.perform(put("/api/panel/productos/" + id + "/disponible").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"disponible\":" + encendido + "}"))
                .andExpect(status().isOk());
    }

    private String carta(int id, String campo) {
        return "$.categorias[*].productos[?(@.id == " + id + ")]." + campo;
    }

    @Test
    @DisplayName("a las 15:00 el panel muestra los productos de noche fuera de horario (apagados)")
    void apagadosAlArrancar() throws Exception {
        reloj.ponerHoraMadrid(MIERCOLES_15H);
        mvc.perform(get("/api/panel/productos").session(iniciarSesion()))
                .andExpect(jsonPath("$[?(@.id == " + PRODUCTO_31 + ")].fueraDeHorario", contains(true)))
                .andExpect(jsonPath("$[?(@.id == " + PRODUCTO_31 + ")].disponible", contains(true)))
                .andExpect(jsonPath("$[?(@.id == " + PRODUCTO_62 + ")].fueraDeHorario", contains(false)));
    }

    @Test
    @DisplayName("encender el Producto 31 a las 15:00 lo pone a la venta (los demás de su sección siguen cerrados)")
    void encenderUno() throws Exception {
        reloj.ponerHoraMadrid(MIERCOLES_15H);
        encender(iniciarSesion(), PRODUCTO_31, true)
                .andExpect(jsonPath("$.fueraDeHorario").value(false))
                .andExpect(jsonPath("$.abiertoHasta").exists());

        pedirCarta()
                .andExpect(jsonPath(carta(PRODUCTO_31, "disponibleAhora"), contains(true)))
                .andExpect(jsonPath(carta(PRODUCTO_35, "motivoNoDisponible"), contains("SOLO_NOCHE")));
        enviarPedido(nuevaClave(), pedido(PRODUCTO_31, 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(6.50))
                .andExpect(jsonPath("$.productosNoIncluidos", empty()));
    }

    @Test
    @DisplayName("a las 03:00 se acaba la jornada y el Producto 31 vuelve a su horario")
    void caducaALasTres() throws Exception {
        reloj.ponerHoraMadrid(MIERCOLES_15H);
        encender(iniciarSesion(), PRODUCTO_31, true);
        reloj.ponerHoraMadrid("2026-11-05T03:05:00");
        pedirCarta().andExpect(jsonPath(carta(PRODUCTO_31, "motivoNoDisponible"), contains("SOLO_NOCHE")));
    }

    @Test
    @DisplayName("apagarlo otra vez fuera de horario lo devuelve a su horario, sin dejarlo agotado")
    void apagarVuelveAlHorario() throws Exception {
        reloj.ponerHoraMadrid(MIERCOLES_15H);
        MockHttpSession s = iniciarSesion();
        encender(s, PRODUCTO_31, true);
        encender(s, PRODUCTO_31, false)
                .andExpect(jsonPath("$.disponible").value(true))
                .andExpect(jsonPath("$.fueraDeHorario").value(true));

        reloj.ponerHoraMadrid("2026-11-06T21:00:00");   // viernes noche: se vende con normalidad
        pedirCarta().andExpect(jsonPath(carta(PRODUCTO_31, "disponibleAhora"), contains(true)));
    }

    @Test
    @DisplayName("encendido a mano por la tarde y apagado ya de noche: queda agotado (no sigue a la venta)")
    void encendidoPorLaTardeYApagadoDeNoche() throws Exception {
        reloj.ponerHoraMadrid("2026-11-06T18:00:00");   // viernes 18:00, fuera de horario
        MockHttpSession s = iniciarSesion();
        encender(s, PRODUCTO_31, true).andExpect(jsonPath("$.abiertoHasta").exists());

        reloj.ponerHoraMadrid("2026-11-06T21:00:00");   // viernes 21:00, ya es de noche
        encender(s, PRODUCTO_31, false)
                .andExpect(jsonPath("$.disponible").value(false))
                .andExpect(jsonPath("$.abiertoHasta").doesNotExist());
        pedirCarta().andExpect(jsonPath(carta(PRODUCTO_31, "motivoNoDisponible"), contains("AGOTADO")));
    }

    @Test
    @DisplayName("apagarlo en su horario (viernes noche) lo marca como agotado")
    void apagarDeNocheEsAgotar() throws Exception {
        reloj.ponerHoraMadrid("2026-11-06T21:00:00");
        encender(iniciarSesion(), PRODUCTO_31, false).andExpect(jsonPath("$.disponible").value(false));
        pedirCarta().andExpect(jsonPath(carta(PRODUCTO_31, "motivoNoDisponible"), contains("AGOTADO")));
    }

    @Test
    @DisplayName("si estaba agotado, encenderlo fuera de horario lo deja disponible y a la venta")
    void agotadoYEncendido() throws Exception {
        MockHttpSession s = iniciarSesion();
        reloj.ponerHoraMadrid("2026-11-06T21:00:00");
        encender(s, PRODUCTO_31, false);
        reloj.ponerHoraMadrid("2026-11-11T15:00:00");   // otro miércoles
        encender(s, PRODUCTO_31, true);
        pedirCarta().andExpect(jsonPath(carta(PRODUCTO_31, "disponibleAhora"), contains(true)));
    }
}
