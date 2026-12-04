package com.proyecto.backend.web;

import com.proyecto.backend.repository.PersonalRepository;
import com.proyecto.backend.service.PersonalService;
import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Cuenta de semi-administrador: todo menos entregar pedidos y encender/apagar el servicio online. */
@DisplayName("Panel: cuenta de semi-administrador")
class SemiadminTest extends ApiTestBase {

    private static final String SEMI_USUARIO = "semi-test";
    private static final String SEMI_PASSWORD = "clave-semi-12345";

    @Autowired PersonalRepository repo;
    @Autowired PasswordEncoder encoder;
    @Autowired TransactionTemplate tx;

    private void arrancarCon(String usuarioSemi, String passwordSemi) {
        tx.executeWithoutResult(s -> new PersonalService(repo, encoder, PANEL_USUARIO, PANEL_PASSWORD,
                usuarioSemi, passwordSemi).run(null));
    }

    private MockHttpSession entrarComoSemi() throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/panel/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"" + SEMI_USUARIO + "\",\"password\":\"" + SEMI_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rol").value("SEMIADMIN"))
                .andReturn().getRequest().getSession(false);
    }

    /** Registra un pedido desde el panel (pendiente de pago) y devuelve su número. */
    private String registrarPedido(MockHttpSession s) throws Exception {
        String json = mvc.perform(post("/api/panel/pedidos").session(s).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"origen\":\"TELEFONO\",\"nombre\":\"Ana\",\"telefono\":null,"
                                + "\"lineas\":[{\"productoId\":" + PRODUCTO_10 + ",\"cantidad\":1}]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(json, "$.numeroPedido");
    }

    @BeforeEach
    void conSemiadmin() {
        arrancarCon(SEMI_USUARIO, SEMI_PASSWORD);
    }

    @Test
    @DisplayName("las dos cuentas quedan activas y la sesión dice el rol de cada una")
    void dosCuentas() throws Exception {
        assertThat(repo.findByUsuario(SEMI_USUARIO)).get().satisfies(p -> {
            assertThat(p.isActivo()).isTrue();
            assertThat(p.getRol()).isEqualTo("SEMIADMIN");
        });
        mvc.perform(get("/api/panel/sesion").session(iniciarSesion())).andExpect(jsonPath("$.rol").value("ADMIN"));
        mvc.perform(get("/api/panel/sesion").session(entrarComoSemi())).andExpect(jsonPath("$.rol").value("SEMIADMIN"));
    }

    @Test
    @DisplayName("puede ver pedidos, registrar pedidos, agotar productos y cambiar el tiempo de espera")
    void puedeCasiTodo() throws Exception {
        MockHttpSession s = entrarComoSemi();
        registrarPedido(s);
        mvc.perform(get("/api/panel/pedidos/hoy").session(s)).andExpect(status().isOk());
        mvc.perform(put("/api/panel/productos/" + PRODUCTO_62 + "/disponible").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"disponible\":false}"))
                .andExpect(status().isOk());
        mvc.perform(put("/api/panel/configuracion").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"tiempoEsperaMin\":30}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tiempoEsperaMin").value(30));
    }

    @Test
    @DisplayName("no puede marcar un pedido como entregado (403); el administrador sí")
    void noPuedeEntregar() throws Exception {
        MockHttpSession s = entrarComoSemi();
        String numero = registrarPedido(s);
        mvc.perform(post("/api/panel/pedidos/" + numero + "/entregar").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"metodoPago\":\"EFECTIVO\"}"))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT estado FROM pedidos WHERE numero_pedido = ?", String.class, numero))
                .isEqualTo("PENDIENTE_PAGO");

        mvc.perform(post("/api/panel/pedidos/" + numero + "/entregar").session(iniciarSesion()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"metodoPago\":\"EFECTIVO\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("no puede encender ni apagar los pedidos online (403 y no cambia nada)")
    void noPuedeTocarElServicio() throws Exception {
        MockHttpSession s = entrarComoSemi();
        mvc.perform(put("/api/panel/configuracion").session(s).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pedidosOnlineActivos\":false}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Solo el administrador puede encender o apagar los pedidos online."));
        assertThat(jdbc.queryForObject("SELECT pedidos_online_activos FROM configuracion_local", Boolean.class)).isTrue();
    }

    @Test
    @DisplayName("con una contraseña corta o el mismo usuario que el administrador, no se crea")
    void variablesNoValidas() {
        jdbc.update("DELETE FROM personal WHERE usuario = ?", SEMI_USUARIO);
        arrancarCon(SEMI_USUARIO, "corta");
        assertThat(repo.findByUsuario(SEMI_USUARIO)).isEmpty();

        arrancarCon(PANEL_USUARIO, SEMI_PASSWORD);
        assertThat(repo.findByUsuario(PANEL_USUARIO)).get().satisfies(p -> assertThat(p.getRol()).isEqualTo("ADMIN"));
        assertThat(repo.existsByUsuarioAndActivoTrue(PANEL_USUARIO)).isTrue();
    }

    @Test
    @DisplayName("si se quita la variable, la cuenta de semi-administrador se desactiva")
    void quitarSemiadmin() {
        arrancarCon("", "");
        assertThat(repo.existsByUsuarioAndActivoTrue(SEMI_USUARIO)).isFalse();
        assertThat(repo.existsByUsuarioAndActivoTrue(PANEL_USUARIO)).isTrue();
    }
}
