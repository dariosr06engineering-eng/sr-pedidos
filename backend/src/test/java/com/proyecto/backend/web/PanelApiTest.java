package com.proyecto.backend.web;

import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("Panel del personal: /api/panel")
class PanelApiTest extends ApiTestBase {

    private MockHttpSession sesion;

    @Nested
    @DisplayName("Acceso")
    class Acceso {

        @Test
        @DisplayName("sin iniciar sesión no se puede ver nada (401)")
        void sinSesion() throws Exception {
            mvc.perform(get("/api/panel/pedidos/hoy")).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/panel/productos")).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/panel/configuracion")).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("contraseña incorrecta: 401 sin decir qué falla")
        void passwordIncorrecta() throws Exception {
            mvc.perform(post("/api/panel/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"usuario\":\"" + PANEL_USUARIO + "\",\"password\":\"otra-cosa-123\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value("Usuario o contraseña incorrectos."));
        }

        @Test
        @DisplayName("usuario inexistente: el mismo 401")
        void usuarioInexistente() throws Exception {
            mvc.perform(post("/api/panel/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"usuario\":\"nadie\",\"password\":\"" + PANEL_PASSWORD + "\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value("Usuario o contraseña incorrectos."));
        }

        @Test
        @DisplayName("la contraseña se guarda con hash Argon2, nunca en claro")
        void passwordConHash() {
            String hash = jdbc.queryForObject("SELECT password_hash FROM personal WHERE usuario = ?", String.class, PANEL_USUARIO);
            assertThat(hash).startsWith("$argon2").doesNotContain(PANEL_PASSWORD);
        }

        @Test
        @DisplayName("con sesión iniciada se accede; /sesion lo confirma")
        void conSesion() throws Exception {
            MockHttpSession s = iniciarSesion();
            mvc.perform(get("/api/panel/sesion").session(s))
                    .andExpect(jsonPath("$.autenticado").value(true))
                    .andExpect(jsonPath("$.usuario").value(PANEL_USUARIO));
            mvc.perform(get("/api/panel/pedidos/hoy").session(s)).andExpect(status().isOk());
        }

        @Test
        @DisplayName("cambiar datos sin token CSRF se rechaza (403)")
        void sinCsrf() throws Exception {
            MockHttpSession s = iniciarSesion();
            mvc.perform(put("/api/panel/configuracion").session(s).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"pedidosOnlineActivos\":false}"))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("tras cerrar sesión ya no se puede entrar")
        void cerrarSesion() throws Exception {
            MockHttpSession s = iniciarSesion();
            mvc.perform(post("/api/panel/logout").session(s).with(csrf())).andExpect(status().isOk());
            mvc.perform(get("/api/panel/pedidos/hoy").session(s)).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("Pedidos del día")
    class PedidosDelDia {

        @BeforeEach
        void entrar() throws Exception {
            sesion = iniciarSesion();
        }

        @Test
        @DisplayName("muestra solo los de hoy, con su código de recogida, más recientes primero")
        void soloHoy() throws Exception {
            reloj.ponerHoraMadrid("2026-11-05T21:00:00");          // ayer
            enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(status().isOk());
            reloj.ponerHoraMadrid("2026-11-06T12:00:00");          // hoy
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1)).andExpect(status().isOk());
            reloj.ponerHoraMadrid("2026-11-06T13:00:00");
            enviarPedido(nuevaClave(), pedido(PRODUCTO_10, 2)).andExpect(status().isOk());

            mvc.perform(get("/api/panel/pedidos/hoy").session(sesion))
                    .andExpect(jsonPath("$", hasSize(2)))
                    .andExpect(jsonPath("$[0].numeroPedido").value("P-000003"))
                    .andExpect(jsonPath("$[0].codigoVerificacion").value(matchesPattern("^[0-9]{4}$")))
                    .andExpect(jsonPath("$[0].lineas[0].cantidad").value(2))
                    .andExpect(jsonPath("$[1].numeroPedido").value("P-000002"));
        }

        @Test
        @DisplayName("marcar como entregado cambia el estado y guarda la hora")
        void entregar() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1));
            reloj.ponerHoraMadrid("2026-11-06T13:40:00");

            mvc.perform(post("/api/panel/pedidos/P-000001/entregar").session(sesion).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.estado").value("ENTREGADO"))
                    .andExpect(jsonPath("$.entregadoEn").exists());

            assertThat(jdbc.queryForObject("SELECT estado FROM pedidos", String.class)).isEqualTo("ENTREGADO");
        }

        @Test
        @DisplayName("entregar dos veces el mismo pedido: 409 avisando de a qué hora se entregó")
        void entregarDosVeces() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1));
            reloj.ponerHoraMadrid("2026-11-06T13:40:00");
            mvc.perform(post("/api/panel/pedidos/P-000001/entregar").session(sesion).with(csrf()))
                    .andExpect(status().isOk());

            reloj.ponerHoraMadrid("2026-11-06T13:45:00");
            mvc.perform(post("/api/panel/pedidos/P-000001/entregar").session(sesion).with(csrf()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail").value(containsString("ya se entregó a las 13:40")));
            // La hora de entrega no cambia
            assertThat(jdbc.queryForObject("SELECT to_char(entregado_en AT TIME ZONE 'Europe/Madrid', 'HH24:MI') FROM pedidos",
                    String.class)).isEqualTo("13:40");
        }

        @Test
        @DisplayName("dos personas marcan a la vez el mismo pedido: solo una lo consigue")
        void entregarALaVez() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1));
            MockHttpSession otra = iniciarSesion();
            java.util.concurrent.ExecutorService hilos = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                java.util.concurrent.Callable<Integer> marcar1 = () -> mvc.perform(post("/api/panel/pedidos/P-000001/entregar")
                        .session(sesion).with(csrf())).andReturn().getResponse().getStatus();
                java.util.concurrent.Callable<Integer> marcar2 = () -> mvc.perform(post("/api/panel/pedidos/P-000001/entregar")
                        .session(otra).with(csrf())).andReturn().getResponse().getStatus();
                var r = hilos.invokeAll(java.util.List.of(marcar1, marcar2));
                assertThat(java.util.List.of(r.get(0).get(), r.get(1).get())).containsExactlyInAnyOrder(200, 409);
            } finally {
                hilos.shutdownNow();
            }
        }

        @Test
        @DisplayName("la jornada va hasta las 03:00: un pedido de las 23:50 sigue en el panel a las 02:30")
        void jornadaHastaLasTres() throws Exception {
            reloj.ponerHoraMadrid("2026-11-06T23:50:00");
            enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(status().isOk());
            reloj.ponerHoraMadrid("2026-11-07T00:40:00");
            enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(status().isOk());

            reloj.ponerHoraMadrid("2026-11-07T02:30:00");
            mvc.perform(get("/api/panel/pedidos/hoy").session(sesion))
                    .andExpect(jsonPath("$", hasSize(2)));

            reloj.ponerHoraMadrid("2026-11-07T03:05:00");   // empieza la jornada siguiente
            mvc.perform(get("/api/panel/pedidos/hoy").session(sesion))
                    .andExpect(jsonPath("$", hasSize(0)));
        }

        @Test
        @DisplayName("entregar un pedido que no existe: 404")
        void entregarInexistente() throws Exception {
            mvc.perform(post("/api/panel/pedidos/P-999999/entregar").session(sesion).with(csrf()))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("Productos disponibles / agotados")
    class Productos {

        @BeforeEach
        void entrar() throws Exception {
            sesion = iniciarSesion();
        }

        @Test
        @DisplayName("lista todos los productos con su disponibilidad")
        void lista() throws Exception {
            mvc.perform(get("/api/panel/productos").session(sesion))
                    .andExpect(jsonPath("$", hasSize(38)))
                    .andExpect(jsonPath("$[*].disponible", everyItem(is(true))));
        }

        @Test
        @DisplayName("marcar un producto como agotado se ve en la carta y no se cobra en los pedidos")
        void marcarAgotado() throws Exception {
            mvc.perform(put("/api/panel/productos/" + PRODUCTO_62 + "/disponible").session(sesion).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"disponible\":false}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.disponible").value(false));

            pedirCarta().andExpect(jsonPath("$.categorias[*].productos[?(@.id == 62)].motivoNoDisponible", contains("AGOTADO")));
            enviarPedido(nuevaClave(), pedido(PRODUCTO_10, 1, PRODUCTO_62, 1))
                    .andExpect(jsonPath("$.total").value(9.00))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("AGOTADO"));

            // y volver a ponerlo disponible
            mvc.perform(put("/api/panel/productos/" + PRODUCTO_62 + "/disponible").session(sesion).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"disponible\":true}"))
                    .andExpect(jsonPath("$.disponible").value(true));
        }

        @Test
        @DisplayName("producto inexistente: 404")
        void inexistente() throws Exception {
            mvc.perform(put("/api/panel/productos/999/disponible").session(sesion).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"disponible\":false}"))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("Servicio de pedidos online y tiempo de espera")
    class Servicio {

        @BeforeEach
        void entrar() throws Exception {
            sesion = iniciarSesion();
        }

        private void configurar(String json) throws Exception {
            mvc.perform(put("/api/panel/configuracion").session(sesion).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("por defecto: servicio activo y 45 minutos de espera")
        void valoresPorDefecto() throws Exception {
            mvc.perform(get("/api/panel/configuracion").session(sesion))
                    .andExpect(jsonPath("$.pedidosOnlineActivos").value(true))
                    .andExpect(jsonPath("$.tiempoEsperaMin").value(45));
            pedirCarta()
                    .andExpect(jsonPath("$.pedidosOnlineActivos").value(true))
                    .andExpect(jsonPath("$.tiempoEsperaMin").value(45));
        }

        @Test
        @DisplayName("con el servicio inactivo no se registran pedidos (503) y la carta lo indica")
        void servicioInactivo() throws Exception {
            configurar("{\"pedidosOnlineActivos\":false}");

            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail").value(containsString("no está aceptando pedidos online")));
            assertThat(contar("pedidos")).isZero();
            pedirCarta().andExpect(jsonPath("$.pedidosOnlineActivos").value(false));

            configurar("{\"pedidosOnlineActivos\":true}");
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1)).andExpect(status().isOk());
        }

        @Test
        @DisplayName("la hora estimada de recogida = hora del pedido + tiempo de espera")
        void horaEstimada() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1))
                    .andExpect(jsonPath("$.recogidaEstimada").value(startsWith("2026-11-06T13:45:00")));

            configurar("{\"tiempoEsperaMin\":20}");
            String json = enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1))
                    .andReturn().getResponse().getContentAsString();
            assertThat(json).contains("\"recogidaEstimada\":\"2026-11-06T13:20:00");
        }

        @Test
        @DisplayName("cambiar solo el tiempo de espera no toca el estado del servicio")
        void cambioParcial() throws Exception {
            configurar("{\"tiempoEsperaMin\":30}");
            mvc.perform(get("/api/panel/configuracion").session(sesion))
                    .andExpect(jsonPath("$.pedidosOnlineActivos").value(true))
                    .andExpect(jsonPath("$.tiempoEsperaMin").value(30));
        }

        @Test
        @DisplayName("tiempo de espera fuera de rango (5–240 min): 400")
        void tiempoFueraDeRango() throws Exception {
            for (String valor : new String[]{"2", "300"}) {
                mvc.perform(put("/api/panel/configuracion").session(sesion).with(csrf())
                                .contentType(MediaType.APPLICATION_JSON).content("{\"tiempoEsperaMin\":" + valor + "}"))
                        .andExpect(status().isBadRequest());
            }
        }
    }
}
