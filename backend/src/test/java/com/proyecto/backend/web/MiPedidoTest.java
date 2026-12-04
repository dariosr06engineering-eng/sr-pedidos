package com.proyecto.backend.web;

import com.jayway.jsonpath.JsonPath;
import com.proyecto.backend.config.CuentaActivaFilter;
import com.proyecto.backend.service.InformeSemanalService;
import com.proyecto.backend.service.PersonalService;
import com.proyecto.backend.support.ApiTestBase;
import com.proyecto.backend.support.PasarelaDePrueba;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Enlace «Mi pedido» y protección contra pagos antiguos: un cobro da UN pedido, también después
 * de que el informe semanal vacíe los pedidos.
 */
@DisplayName("Mi pedido y pagos antiguos")
class MiPedidoTest extends ApiTestBase {

    @Autowired InformeSemanalService informe;
    @Autowired PersonalService personal;

    /** Paga un pedido y devuelve [sesión, token]. */
    private String[] pagarPedido() throws Exception {
        var inicio = iniciarPago(nuevaClave(), pedido(PRODUCTO_2, 1, PRODUCTO_61, 2)).andExpect(status().isCreated());
        String sesion = sesionDe(inicio);
        pasarela.pagarConTarjeta(sesion);
        String json = consultarPago(sesion).andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenConsulta").value(matchesPattern("^[0-9a-f]{64}$")))
                .andReturn().getResponse().getContentAsString();
        return new String[]{sesion, JsonPath.read(json, "$.tokenConsulta")};
    }

    @Test
    @DisplayName("con el enlace se ve el pedido: número, código, fecha y estado actual")
    void verPedidoConElEnlace() throws Exception {
        String token = pagarPedido()[1];

        mvc.perform(get("/api/pedidos/" + token))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.numeroPedido").value("P-000001"))
                .andExpect(jsonPath("$.fechaPedido").exists())
                .andExpect(jsonPath("$.estado").value("PAGADO"))
                .andExpect(jsonPath("$.lineas.length()").value(2));

        // Cuando lo entregan, el enlace muestra el estado nuevo
        MockHttpSession sesion = iniciarSesion();
        mvc.perform(post("/api/panel/pedidos/P-000001/entregar").session(sesion)
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/pedidos/" + token)).andExpect(jsonPath("$.estado").value("ENTREGADO"));
    }

    @Test
    @DisplayName("un enlace inventado o mal formado responde 404")
    void enlaceInventado() throws Exception {
        pagarPedido();
        mvc.perform(get("/api/pedidos/" + "a".repeat(64))).andExpect(status().isNotFound());
        mvc.perform(get("/api/pedidos/no-es-un-token")).andExpect(status().isNotFound());
        mvc.perform(get("/api/pedidos/" + "A".repeat(64))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("cada pedido tiene su propio enlace")
    void enlacesDistintos() throws Exception {
        assertThat(pagarPedido()[1]).isNotEqualTo(pagarPedido()[1]);
    }

    @Test
    @DisplayName("tras el informe semanal, un pago antiguo NO vuelve a crear el pedido (410) y el enlace da 404")
    void pagoAntiguoNoSeRepite() throws Exception {
        reloj.ponerHoraMadrid("2026-11-02T13:00:00");   // lunes de la semana anterior
        String[] pago = pagarPedido();
        reloj.ponerHoraMadrid("2026-11-09T04:00:00");
        informe.generarYVaciar();
        assertThat(contar("pedidos")).isZero();

        // El cliente vuelve a abrir la dirección de vuelta de Stripe una semana después
        reloj.ponerHoraMadrid("2026-11-10T13:00:00");
        consultarPago(pago[0])
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.motivo").value("PEDIDO_ANTIGUO"))
                .andExpect(jsonPath("$.numeroPedido").value("P-000001"));
        // …ni tampoco un aviso de la pasarela reenviado
        mvc.perform(post("/api/pagos/prueba/aviso")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(PasarelaDePrueba.CABECERA_FIRMA, PasarelaDePrueba.FIRMA_VALIDA)
                        .content("{\"tipo\":\"pago_completado\",\"sesion\":\"" + pago[0] + "\"}"))
                .andExpect(status().isOk());

        assertThat(contar("pedidos")).isZero();
        assertThat(pasarela.vecesCobrado(pago[0])).isEqualTo(1);
        mvc.perform(get("/api/pedidos/" + pago[1])).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("el cobro queda apuntado (sin datos personales) en cobros_procesados")
    void cobroApuntado() throws Exception {
        String sesion = pagarPedido()[0];
        List<String> numero = jdbc.queryForList(
                "SELECT numero_pedido FROM cobros_procesados WHERE referencia_pago = ?", String.class, sesion);
        assertThat(numero).containsExactly("P-000001");
    }

    @Test
    @DisplayName("si el cobro falla al confirmar, no queda apuntado (se puede reintentar)")
    void cobroFallidoNoSeApunta() throws Exception {
        var inicio = iniciarPago(nuevaClave(), pedido(PRODUCTO_10, 1)).andExpect(status().isCreated());
        String sesion = sesionDe(inicio);
        pasarela.pagarConTarjeta(sesion);
        pasarela.setFallarAlCobrar(true);
        consultarPago(sesion).andExpect(status().isBadGateway());
        assertThat(contar("cobros_procesados")).isZero();

        pasarela.setFallarAlCobrar(false);
        consultarPago(sesion).andExpect(status().isOk());
        assertThat(contar("cobros_procesados")).isEqualTo(1);
    }

    @Test
    @DisplayName("una sesión de una cuenta desactivada se cierra también con la ruta codificada (/%61pi/panel/…)")
    void cuentaDesactivadaRutaCodificada() throws Exception {
        jdbc.update("UPDATE personal SET activo = FALSE");
        var filtro = new CuentaActivaFilter(personal);
        var req = new MockHttpServletRequest("GET", "/%61pi/panel/pedidos/hoy");
        req.setSession(new org.springframework.mock.web.MockHttpSession());
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                PANEL_USUARIO, null, List.of(new SimpleGrantedAuthority("ROLE_PERSONAL"))));
        try {
            filtro.doFilter(req, new MockHttpServletResponse(), new MockFilterChain());
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    @DisplayName("con pagos reales, sin URL_PUBLICA (o sin https) la aplicación no arranca")
    void pagosRealesExigenUrlPublica() {
        var real = new PasarelaDePrueba(Clock.systemUTC()) {
            @Override public boolean modoReal() { return true; }
        };
        assertThatThrownBy(() -> new PagoController(null, real, ""))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("URL_PUBLICA");
        assertThatThrownBy(() -> new PagoController(null, real, "http://midominio.es"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("https://");
        new PagoController(null, real, "https://midominio.es/");   // bien
    }
}
