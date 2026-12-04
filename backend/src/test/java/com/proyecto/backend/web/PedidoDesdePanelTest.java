package com.proyecto.backend.web;

import com.proyecto.backend.service.InformeSemanalService;
import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Pedidos registrados por el personal en el panel (por teléfono o en el local), que se cobran al entregarlos. */
@DisplayName("Panel: registrar pedidos por teléfono o en el local")
class PedidoDesdePanelTest extends ApiTestBase {

    private MockHttpSession sesion;

    @BeforeEach
    void entrar() throws Exception {
        sesion = iniciarSesion();
    }

    private static String cuerpo(String origen, String nombre, String telefono, int... idYCantidad) {
        StringBuilder lineas = new StringBuilder();
        for (int i = 0; i < idYCantidad.length; i += 2) {
            if (i > 0) lineas.append(',');
            lineas.append("{\"productoId\":").append(idYCantidad[i]).append(",\"cantidad\":").append(idYCantidad[i + 1]).append('}');
        }
        return "{\"origen\":\"" + origen + "\",\"nombre\":\"" + nombre + "\","
                + "\"telefono\":" + (telefono == null ? "null" : "\"" + telefono + "\"") + ",\"lineas\":[" + lineas + "]}";
    }

    private ResultActions registrar(String cuerpo) throws Exception {
        return mvc.perform(post("/api/panel/pedidos").session(sesion).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private ResultActions entregar(String numero, String metodo) throws Exception {
        var peticion = post("/api/panel/pedidos/" + numero + "/entregar").session(sesion).with(csrf());
        if (metodo != null) peticion.contentType(MediaType.APPLICATION_JSON).content("{\"metodoPago\":\"" + metodo + "\"}");
        return mvc.perform(peticion);
    }

    @Nested
    @DisplayName("Registrar")
    class Registrar {

        @Test
        @DisplayName("un pedido por teléfono queda pendiente de pago, con número, código y recogida según el tiempo de espera")
        void porTelefono() throws Exception {
            registrar(cuerpo("TELEFONO", "Juan", "600 111 222", PRODUCTO_10, 1, PRODUCTO_61, 2))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.numeroPedido").value("P-000001"))
                    .andExpect(jsonPath("$.codigoVerificacion").value(matchesPattern("^[0-9]{4}$")))
                    .andExpect(jsonPath("$.estado").value("PENDIENTE_PAGO"))
                    .andExpect(jsonPath("$.origen").value("TELEFONO"))
                    .andExpect(jsonPath("$.nombreCliente").value("Juan"))
                    .andExpect(jsonPath("$.telefonoContacto").value("600 111 222"))
                    .andExpect(jsonPath("$.total").value(13.00))
                    .andExpect(jsonPath("$.metodoPago").doesNotExist())
                    .andExpect(jsonPath("$.recogidaEstimada").value(startsWith("2026-11-06T13:45")));   // 13:00 + 45 min (hora de Madrid)

            assertThat(contar("pedidos")).isEqualTo(1);
            assertThat(contar("pagos")).isZero();                     // aún no se ha cobrado
            assertThat(contar("tickets_impresion")).isEqualTo(1);    // va a la cola de impresión
            assertThat(jdbc.queryForObject("SELECT email_contacto FROM pedidos", String.class)).isNull();
        }

        @Test
        @DisplayName("en el local y solo con el nombre (sin teléfono)")
        void enElLocal() throws Exception {
            registrar(cuerpo("LOCAL", "Ana", null, PRODUCTO_2, 1))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.origen").value("LOCAL"))
                    .andExpect(jsonPath("$.telefonoContacto").doesNotExist());
        }

        @Test
        @DisplayName("usa el tiempo de espera del local en ese momento (el mismo que ve la web)")
        void tiempoDeEspera() throws Exception {
            jdbc.update("UPDATE configuracion_local SET tiempo_espera_min = 20");
            registrar(cuerpo("TELEFONO", "Juan", null, PRODUCTO_62, 1))
                    .andExpect(jsonPath("$.recogidaEstimada").value(startsWith("2026-11-06T13:20")));
        }

        @Test
        @DisplayName("se pueden añadir productos agotados o fuera de horario (el panel solo avisa)")
        void agotadosYFueraDeHorario() throws Exception {
            jdbc.update("UPDATE productos SET disponible = FALSE WHERE id = ?", PRODUCTO_62);
            registrar(cuerpo("TELEFONO", "Juan", null, PRODUCTO_62, 1, PRODUCTO_31, 1))   // Producto 62 agotado, producto de noche a mediodía
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.lineas", hasSize(2)))
                    .andExpect(jsonPath("$.total").value(7.50))
                    .andExpect(jsonPath("$.productosNoIncluidos", empty()));
        }

        @Test
        @DisplayName("no depende del servicio online: con los pedidos online desactivados se sigue pudiendo registrar")
        void sinServicioOnline() throws Exception {
            jdbc.update("UPDATE configuracion_local SET pedidos_online_activos = FALSE");
            pasarela.setConfigurada(false);
            registrar(cuerpo("LOCAL", "Ana", null, PRODUCTO_62, 1)).andExpect(status().isCreated());
        }

        @Test
        @DisplayName("comparte la numeración con los pedidos de la web")
        void numeracionCompartida() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(jsonPath("$.numeroPedido").value("P-000001"));
            registrar(cuerpo("TELEFONO", "Juan", null, PRODUCTO_62, 1)).andExpect(jsonPath("$.numeroPedido").value("P-000002"));
        }

        @Test
        @DisplayName("un producto que no existe: 422 y no se guarda nada")
        void productoInexistente() throws Exception {
            registrar(cuerpo("TELEFONO", "Juan", null, PRODUCTO_10, 1, NO_EXISTE, 1)).andExpect(status().isUnprocessableEntity());
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("datos no válidos: nombre vacío, sin productos, teléfono con letras, origen web (400/422)")
        void validacion() throws Exception {
            registrar(cuerpo("TELEFONO", "  ", null, PRODUCTO_62, 1)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campos.nombre").exists());
            registrar(cuerpo("TELEFONO", "Juan", null)).andExpect(status().isBadRequest());
            registrar(cuerpo("TELEFONO", "Juan", "llámame", PRODUCTO_62, 1)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campos.telefono").exists());
            registrar(cuerpo("ONLINE", "Juan", null, PRODUCTO_62, 1)).andExpect(status().isUnprocessableEntity());
            registrar(cuerpo("OTRO", "Juan", null, PRODUCTO_62, 1)).andExpect(status().isBadRequest());
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("sin sesión del panel (401) o sin token CSRF (403) no se puede registrar")
        void seguridad() throws Exception {
            mvc.perform(post("/api/panel/pedidos").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(cuerpo("TELEFONO", "Juan", null, PRODUCTO_62, 1))).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/panel/pedidos").session(sesion).contentType(MediaType.APPLICATION_JSON)
                    .content(cuerpo("TELEFONO", "Juan", null, PRODUCTO_62, 1))).andExpect(status().isForbidden());
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("aparece en los pedidos de hoy con su origen, pendiente de pago")
        void enPedidosDeHoy() throws Exception {
            registrar(cuerpo("TELEFONO", "Juan", null, PRODUCTO_62, 1));
            enviarPedido(nuevaClave(), pedido(PRODUCTO_10, 1));

            mvc.perform(get("/api/panel/pedidos/hoy").session(sesion))
                    .andExpect(jsonPath("$[?(@.numeroPedido == 'P-000001')].origen", contains("TELEFONO")))
                    .andExpect(jsonPath("$[?(@.numeroPedido == 'P-000001')].estado", contains("PENDIENTE_PAGO")))
                    .andExpect(jsonPath("$[?(@.numeroPedido == 'P-000002')].origen", contains("ONLINE")))
                    .andExpect(jsonPath("$[?(@.numeroPedido == 'P-000002')].metodoPago", contains("TARJETA")));
        }
    }

    @Nested
    @DisplayName("Cobrar y entregar")
    class CobrarYEntregar {

        @Test
        @DisplayName("sin decir cómo ha pagado no se puede entregar (422) y sigue pendiente")
        void sinMetodo() throws Exception {
            registrar(cuerpo("TELEFONO", "Juan", null, PRODUCTO_62, 2));
            entregar("P-000001", null)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.detail").value(containsString("pendiente de pago")));
            assertThat(jdbc.queryForObject("SELECT estado FROM pedidos", String.class)).isEqualTo("PENDIENTE_PAGO");
            assertThat(contar("pagos")).isZero();
        }

        @Test
        @DisplayName("cobrar en efectivo y entregar: queda entregado y se apunta el pago")
        void efectivo() throws Exception {
            registrar(cuerpo("TELEFONO", "Juan", null, PRODUCTO_62, 2));
            entregar("P-000001", "EFECTIVO")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.estado").value("ENTREGADO"))
                    .andExpect(jsonPath("$.metodoPago").value("EFECTIVO"));

            assertThat(jdbc.queryForObject("SELECT metodo_pago FROM pagos", String.class)).isEqualTo("EFECTIVO");
            assertThat(jdbc.queryForObject("SELECT monto FROM pagos", BigDecimal.class)).isEqualByComparingTo("2.00");
            assertThat(jdbc.queryForObject("SELECT estado FROM pagos", String.class)).isEqualTo("COMPLETADO");
        }

        @Test
        @DisplayName("cobrar con tarjeta en el local")
        void tarjetaLocal() throws Exception {
            registrar(cuerpo("LOCAL", "Ana", null, PRODUCTO_10, 1));
            entregar("P-000001", "TARJETA_LOCAL").andExpect(jsonPath("$.metodoPago").value("TARJETA_LOCAL"));
        }

        @Test
        @DisplayName("cobrar dos veces el mismo pedido: 409 y un solo pago")
        void dosVeces() throws Exception {
            registrar(cuerpo("TELEFONO", "Juan", null, PRODUCTO_62, 1));
            entregar("P-000001", "EFECTIVO").andExpect(status().isOk());
            entregar("P-000001", "EFECTIVO")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail").value(containsString("ya se entregó")));
            assertThat(contar("pagos")).isEqualTo(1);
        }

        @Test
        @DisplayName("un método de pago inventado se rechaza (400)")
        void metodoInventado() throws Exception {
            registrar(cuerpo("TELEFONO", "Juan", null, PRODUCTO_62, 1));
            entregar("P-000001", "CHEQUE").andExpect(status().isBadRequest());
            assertThat(contar("pagos")).isZero();
        }

        @Test
        @DisplayName("los pedidos de la web se siguen entregando sin indicar pago (ya están pagados)")
        void pedidoWeb() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1));
            entregar("P-000001", null)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.metodoPago").value("TARJETA"));
            assertThat(contar("pagos")).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("Informe semanal")
    class Informe {

        @Autowired InformeSemanalService informe;

        @Test
        @DisplayName("solo cuenta como vendido lo cobrado; los pedidos del panel no recogidos salen aparte")
        void cobradoYSinCobrar() throws Exception {
            Path carpeta = Path.of("target/informes-test");
            if (Files.exists(carpeta)) try (var a = Files.list(carpeta)) { for (Path p : a.toList()) Files.delete(p); }

            reloj.ponerHoraMadrid("2026-11-02T13:00:00");
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1));                                // web: 14,00 con tarjeta
            registrar(cuerpo("TELEFONO", "Juan", null, PRODUCTO_10, 1));                  // 9,00, se cobra
            entregar("P-000002", "EFECTIVO");
            registrar(cuerpo("LOCAL", "Ana", null, PRODUCTO_62, 3));                             // 3,00, nunca se recoge
            reloj.ponerHoraMadrid("2026-11-09T04:00:00");

            String csv = Files.readString(informe.generarYVaciar().orElseThrow(), StandardCharsets.UTF_8);

            assertThat(csv).contains("\"Pedidos\";\"2\"")
                    .contains("\"Total vendido (IVA incl.)\";\"23,00 €\"")
                    .contains("\"Cobrado con Efectivo (local)\";\"9,00 €\"")
                    .contains("\"Cobrado con Tarjeta (web)\";\"14,00 €\"")
                    .contains("\"Pedidos del panel sin cobrar (no recogidos)\";\"1\";\"3,00 €\"")
                    .contains("\"Teléfono\";\"Efectivo (local)\"")
                    .contains("\"Local\";\"Sin cobrar\"");
            // Lo no cobrado no entra en el resumen de ventas (sí en el detalle, como «Sin cobrar»)
            String resumen = csv.substring(csv.indexOf("RESUMEN POR PRODUCTO"), csv.indexOf("Nº pedido"));
            assertThat(resumen).contains("Producto 2").contains("Producto 10").doesNotContain("Producto 62");
            assertThat(contar("pedidos")).isZero();
        }
    }
}
