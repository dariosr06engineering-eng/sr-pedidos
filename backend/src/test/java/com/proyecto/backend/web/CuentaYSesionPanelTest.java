package com.proyecto.backend.web;

import com.proyecto.backend.repository.PersonalRepository;
import com.proyecto.backend.service.PersonalService;
import com.proyecto.backend.support.ApiTestBase;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("Panel: cuenta del local, sesión y CSRF")
class CuentaYSesionPanelTest extends ApiTestBase {

    @Autowired PersonalRepository repo;
    @Autowired PasswordEncoder encoder;
    @Autowired TransactionTemplate tx;

    /** Ejecuta el arranque de la cuenta como si las variables de entorno fueran estas. */
    private void arrancarCon(String usuario, String password) {
        tx.executeWithoutResult(s -> new PersonalService(repo, encoder, usuario, password).run(null));
    }

    private boolean activa(String usuario) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT activo FROM personal WHERE usuario = ?", Boolean.class, usuario));
    }

    @Nested
    @DisplayName("Una sola cuenta activa")
    class UnaCuenta {

        @Test
        @DisplayName("al cambiar PANEL_USUARIO, la cuenta anterior queda desactivada y ya no puede entrar")
        void cambioDeUsuario() throws Exception {
            arrancarCon("tienda-nueva", "otra-clave-larga-1");

            assertThat(activa("tienda-nueva")).isTrue();
            assertThat(activa(PANEL_USUARIO)).isFalse();
            mvc.perform(post("/api/panel/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"usuario\":\"" + PANEL_USUARIO + "\",\"password\":\"" + PANEL_PASSWORD + "\"}"))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("volver a un usuario anterior lo reactiva")
        void volverAlAnterior() {
            arrancarCon("tienda-nueva", "otra-clave-larga-1");
            arrancarCon(PANEL_USUARIO, PANEL_PASSWORD);

            assertThat(activa(PANEL_USUARIO)).isTrue();
            assertThat(activa("tienda-nueva")).isFalse();
        }

        @Test
        @DisplayName("sin variables de entorno no queda ninguna cuenta activa")
        void sinVariables() {
            arrancarCon("", "");
            assertThat(repo.existsByActivoTrue()).isFalse();
        }

        @Test
        @DisplayName("con una contraseña de menos de 10 caracteres no queda ninguna cuenta activa")
        void passwordCorta() {
            arrancarCon(PANEL_USUARIO, "corta");
            assertThat(repo.existsByActivoTrue()).isFalse();
        }
    }

    @Nested
    @DisplayName("Sin cuenta activa no se aceptan pedidos")
    class SinCuenta {

        @Test
        @DisplayName("POST /api/pagos responde 503 y la carta indica que no se aceptan pedidos")
        void noSeAceptanPedidos() throws Exception {
            jdbc.execute("UPDATE personal SET activo = FALSE");

            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1))
                    .andExpect(status().isServiceUnavailable());
            assertThat(contar("pedidos")).isZero();
            pedirCarta().andExpect(jsonPath("$.pedidosOnlineActivos").value(false));
        }

        @Test
        @DisplayName("al volver a activar la cuenta se aceptan de nuevo")
        void vuelveAAceptar() throws Exception {
            jdbc.execute("UPDATE personal SET activo = FALSE");
            jdbc.execute("UPDATE personal SET activo = TRUE");
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1)).andExpect(status().isOk());
        }
    }

    @Nested
    @DisplayName("Sesión")
    class Sesion {

        @Test
        @DisplayName("si la cuenta se desactiva, su sesión abierta se cierra (401)")
        void cierraSesion() throws Exception {
            MockHttpSession s = iniciarSesion();
            mvc.perform(get("/api/panel/pedidos/hoy").session(s)).andExpect(status().isOk());

            jdbc.execute("UPDATE personal SET activo = FALSE");

            mvc.perform(get("/api/panel/pedidos/hoy").session(s)).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/panel/sesion").session(s)).andExpect(jsonPath("$.autenticado").value(false));
        }

        @Test
        @DisplayName("al iniciar sesión cambia el identificador de sesión (contra la fijación de sesión)")
        void cambiaIdDeSesion() throws Exception {
            MockHttpSession previa = new MockHttpSession();
            String idAntes = previa.getId();
            MvcResult r = mvc.perform(post("/api/panel/login").session(previa).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"usuario\":\"" + PANEL_USUARIO + "\",\"password\":\"" + PANEL_PASSWORD + "\"}"))
                    .andExpect(status().isOk()).andReturn();
            assertThat(r.getRequest().getSession(false).getId()).isNotEqualTo(idAntes);
        }

        @Test
        @DisplayName("al iniciar sesión se descarta el token CSRF anterior")
        void renuevaCsrf() throws Exception {
            mvc.perform(post("/api/panel/login").cookie(new Cookie("XSRF-TOKEN", "token-viejo"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"usuario\":\"" + PANEL_USUARIO + "\",\"password\":\"" + PANEL_PASSWORD + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(cookie().maxAge("XSRF-TOKEN", 0));
        }

        @Test
        @DisplayName("sin sesión no se puede cambiar nada (entregar, productos, configuración)")
        void escriturasSinSesion() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1));
            mvc.perform(post("/api/panel/pedidos/P-000001/entregar").with(csrf())).andExpect(status().isUnauthorized());
            mvc.perform(put("/api/panel/productos/" + PRODUCTO_62 + "/disponible").with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"disponible\":false}")).andExpect(status().isUnauthorized());
            mvc.perform(put("/api/panel/configuracion").with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"pedidosOnlineActivos\":false}")).andExpect(status().isUnauthorized());

            assertThat(jdbc.queryForObject("SELECT estado FROM pedidos", String.class)).isEqualTo("PAGADO");
            assertThat(jdbc.queryForObject("SELECT disponible FROM productos WHERE id = ?", Boolean.class, PRODUCTO_62)).isTrue();
        }

        @Test
        @DisplayName("un nombre de usuario con caracteres de control se rechaza (400)")
        void usuarioConControl() throws Exception {
            mvc.perform(post("/api/panel/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"usuario\":\"local\\u001b\",\"password\":\"" + PANEL_PASSWORD + "\"}"))
                    .andExpect(status().isBadRequest());
        }
    }

    @Nested
    @DisplayName("CORS del panel (servidor de desarrollo en el 5500)")
    class Cors {

        @Test
        @DisplayName("desde localhost:5500 se permite enviar la cookie de sesión")
        void origenPermitido() throws Exception {
            mvc.perform(options("/api/panel/pedidos/hoy")
                            .header("Origin", "http://localhost:5500")
                            .header("Access-Control-Request-Method", "GET"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
        }

        @Test
        @DisplayName("otra web no puede")
        void origenNoPermitido() throws Exception {
            mvc.perform(options("/api/panel/pedidos/hoy")
                            .header("Origin", "https://web-maliciosa.example")
                            .header("Access-Control-Request-Method", "GET"))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("la web principal se sirve en / (sin redirigir a /templates/index.html)")
    void raiz() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("/templates/index.html"));
        mvc.perform(get("/panel")).andExpect(forwardedUrl("/panel/index.html"));
        mvc.perform(get("/panel/")).andExpect(forwardedUrl("/panel/index.html"))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")));
    }
}
