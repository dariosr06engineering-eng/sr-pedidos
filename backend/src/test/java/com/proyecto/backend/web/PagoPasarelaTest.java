package com.proyecto.backend.web;

import com.proyecto.backend.support.ApiTestBase;
import com.proyecto.backend.support.PasarelaDePrueba;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Pago con la pasarela (cobro en dos pasos) usando la pasarela simulada de los tests.
 * Lo que se comprueba aquí vale igual para Stripe: la aplicación solo habla con la interfaz.
 */
@DisplayName("Pago con la pasarela: cobro en dos pasos")
class PagoPasarelaTest extends ApiTestBase {

    private String iniciar(int... idYCantidad) throws Exception {
        return sesionDe(iniciarPago(nuevaClave(), pedido(idYCantidad)).andExpect(status().isCreated()));
    }

    private ResultActions aviso(String sesion, String firma) throws Exception {
        return mvc.perform(post("/api/pagos/prueba/aviso")
                .contentType(MediaType.APPLICATION_JSON)
                .header(PasarelaDePrueba.CABECERA_FIRMA, firma)
                .content("{\"tipo\":\"pago_completado\",\"sesion\":\"" + sesion + "\"}"));
    }

    @Nested
    @DisplayName("Antes de pagar")
    class AntesDePagar {

        @Test
        @DisplayName("iniciar el pago devuelve la página de pago y NO guarda nada en la base de datos")
        void iniciarNoGuardaNada() throws Exception {
            iniciarPago(nuevaClave(), pedido(PRODUCTO_2, 1, PRODUCTO_61, 2))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.sesionId").value(startsWith("cs_test_")))
                    .andExpect(jsonPath("$.urlPago").value(startsWith("https://")))
                    .andExpect(jsonPath("$.total").value(18.00))
                    .andExpect(jsonPath("$.productosNoIncluidos", empty()));

            assertThat(contar("pedidos")).isZero();
            assertThat(contar("pagos")).isZero();
            assertThat(contar("tickets_impresion")).isZero();
        }

        @Test
        @DisplayName("la pasarela cobra los precios de la base de datos y vuelve a la web al terminar")
        void datosDelCobro() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1, PRODUCTO_62, 3);
            var datos = pasarela.datos(sesion);

            assertThat(pasarela.autorizado(sesion)).isEqualTo(1700);   // 14,00 + 3 × 1,00
            assertThat(datos.lineas()).extracting("nombre").containsExactly("Producto 2", "Producto 62");
            assertThat(datos.email()).isEqualTo("test@ejemplo.com");
            assertThat(datos.urlExito()).endsWith("/?pago={CHECKOUT_SESSION_ID}#/pago");
            assertThat(datos.urlCancelacion()).endsWith("/#/checkout");
        }

        @Test
        @DisplayName("lo que ya no se puede pedir no se cobra y se avisa antes de pagar")
        void excluidoAlEmpezar() throws Exception {
            iniciarPago(nuevaClave(), pedido(PRODUCTO_10, 1, PRODUCTO_31, 1))   // producto de noche a mediodía
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.total").value(9.00))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("SOLO_NOCHE"));
        }

        @Test
        @DisplayName("sin pagar, consultar el pago responde 202 (pendiente) y no hay pedido")
        void sinPagarNoHayPedido() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);

            consultarPago(sesion)
                    .andExpect(status().isAccepted())
                    .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                    .andExpect(jsonPath("$.numeroPedido").doesNotExist());
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("si el cliente abandona el pago (caduca), 410: no se cobra ni se registra nada")
        void pagoAbandonado() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            pasarela.caducar(sesion);

            consultarPago(sesion)
                    .andExpect(status().isGone())
                    .andExpect(jsonPath("$.detail").value(containsString("ningún cargo")));
            assertThat(contar("pedidos")).isZero();
            assertThat(pasarela.cobrado(sesion)).isZero();
        }

        @Test
        @DisplayName("sin pasarela configurada (falta la clave) no se aceptan pedidos (503)")
        void sinPasarela() throws Exception {
            pasarela.setConfigurada(false);
            pedirCarta().andExpect(jsonPath("$.pedidosOnlineActivos").value(false));
            iniciarPago(nuevaClave(), pedido(PRODUCTO_2, 1)).andExpect(status().isServiceUnavailable());
        }
    }

    @Nested
    @DisplayName("Pago con tarjeta (autorizar y después cobrar)")
    class ConTarjeta {

        @Test
        @DisplayName("al volver el cliente: se cobra el total, se registra el pedido y se devuelve el justificante")
        void pagoNormal() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1, PRODUCTO_61, 2);
            pasarela.pagarConTarjeta(sesion);

            consultarPago(sesion)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.numeroPedido").value("P-000001"))
                    .andExpect(jsonPath("$.estado").value("PAGADO"))
                    .andExpect(jsonPath("$.total").value(18.00))
                    .andExpect(jsonPath("$.metodoPago").value("TARJETA"));

            assertThat(pasarela.cobrado(sesion)).isEqualTo(1800);
            assertThat(pasarela.metadatoDelPago(sesion, "pedido")).isEqualTo("P-000001");
            assertThat(jdbc.queryForObject("SELECT metodo_pago FROM pagos", String.class)).isEqualTo("TARJETA");
            assertThat(jdbc.queryForObject("SELECT pasarela_transaccion_id FROM pagos", String.class)).isEqualTo("pi_" + sesion);
            assertThat(jdbc.queryForObject("SELECT referencia_pago FROM pedidos", String.class)).isEqualTo(sesion);
        }

        @Test
        @DisplayName("si un producto se agota mientras se paga, ese producto NO se cobra (cobro parcial)")
        void agotadoDuranteElPago() throws Exception {
            String sesion = iniciar(PRODUCTO_10, 1, PRODUCTO_62, 2);
            pasarela.pagarConTarjeta(sesion);
            jdbc.update("UPDATE productos SET disponible = FALSE WHERE id = ?", PRODUCTO_62);   // el personal la agota

            consultarPago(sesion)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(9.00))
                    .andExpect(jsonPath("$.lineas", hasSize(1)))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].nombre").value("Producto 62"))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("AGOTADO"));

            assertThat(pasarela.autorizado(sesion)).isEqualTo(1100);
            assertThat(pasarela.cobrado(sesion)).isEqualTo(900);    // los 2 € de las latas no se cobran
        }

        @Test
        @DisplayName("si un ingrediente se agota mientras se paga, lo que lo lleva no se cobra")
        void ingredienteAgotadoDuranteElPago() throws Exception {
            reloj.ponerHoraMadrid("2026-11-06T21:00:00");
            String sesion = iniciar(PRODUCTO_10, 1, 38, 1);   // Producto 38 (lleva el Componente 12)
            pasarela.pagarConTarjeta(sesion);
            jdbc.update("UPDATE ingredientes SET disponible = FALSE WHERE nombre = 'Componente 12'");

            consultarPago(sesion)
                    .andExpect(jsonPath("$.total").value(9.00))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("FALTA_INGREDIENTE"));
            assertThat(pasarela.cobrado(sesion)).isEqualTo(900);
        }

        @Test
        @DisplayName("si se termina la franja de noche mientras se paga, el producto de noche no se cobra")
        void finDeLaNocheDuranteElPago() throws Exception {
            reloj.ponerHoraMadrid("2026-11-07T02:59:00");   // madrugada del sábado: aún es la noche del viernes
            String sesion = iniciar(PRODUCTO_10, 1, PRODUCTO_31, 1);
            pasarela.pagarConTarjeta(sesion);
            reloj.ponerHoraMadrid("2026-11-07T03:01:00");

            consultarPago(sesion)
                    .andExpect(jsonPath("$.total").value(9.00))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("SOLO_NOCHE"));
            assertThat(pasarela.cobrado(sesion)).isEqualTo(900);
        }

        @Test
        @DisplayName("si se agota TODO mientras se paga: 410, se libera la retención y no se gasta número")
        void todoAgotadoDuranteElPago() throws Exception {
            String sesion = iniciar(PRODUCTO_62, 2);
            pasarela.pagarConTarjeta(sesion);
            jdbc.update("UPDATE productos SET disponible = FALSE WHERE id = ?", PRODUCTO_62);

            consultarPago(sesion)
                    .andExpect(status().isGone())
                    .andExpect(jsonPath("$.detail").value(containsString("No se te ha cobrado nada")));
            assertThat(pasarela.cancelado(sesion)).isTrue();
            assertThat(pasarela.cobrado(sesion)).isZero();
            assertThat(contar("pedidos")).isZero();

            // Volver a consultar sigue diciendo que no se ha cobrado
            consultarPago(sesion).andExpect(status().isGone());
            jdbc.update("UPDATE productos SET disponible = TRUE WHERE id = ?", PRODUCTO_62);
            enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(jsonPath("$.numeroPedido").value("P-000001"));
        }

        @Test
        @DisplayName("si el local desactiva los pedidos mientras se paga: 410 y no se cobra nada")
        void localCierraDuranteElPago() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            pasarela.pagarConTarjeta(sesion);
            jdbc.update("UPDATE configuracion_local SET pedidos_online_activos = FALSE");

            consultarPago(sesion)
                    .andExpect(status().isGone())
                    .andExpect(jsonPath("$.detail").value(containsString("dejado de aceptar pedidos")));
            assertThat(pasarela.cancelado(sesion)).isTrue();
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("se cobra el precio con el que se empezó a pagar, aunque cambie entretanto")
        void precioAutorizado() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            pasarela.pagarConTarjeta(sesion);
            jdbc.update("UPDATE productos SET precio_unitario = 99 WHERE id = ?", PRODUCTO_2);
            try {
                consultarPago(sesion).andExpect(jsonPath("$.total").value(14.00));
                assertThat(pasarela.cobrado(sesion)).isEqualTo(1400);
                assertThat(jdbc.queryForObject("SELECT precio_unitario_historico FROM detalles_pedido", BigDecimal.class))
                        .isEqualByComparingTo("14.00");
            } finally {
                jdbc.update("UPDATE productos SET precio_unitario = 14.00 WHERE id = ?", PRODUCTO_2);
            }
        }

        @Test
        @DisplayName("si el cobro falla, no queda pedido (502); al reintentar se completa")
        void falloAlCobrar() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            pasarela.pagarConTarjeta(sesion);
            pasarela.setFallarAlCobrar(true);

            consultarPago(sesion).andExpect(status().isBadGateway());
            assertThat(contar("pedidos")).isZero();
            assertThat(contar("pagos")).isZero();

            pasarela.setFallarAlCobrar(false);
            consultarPago(sesion).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(14.00));
            assertThat(contar("pedidos")).isEqualTo(1);
        }

        @Test
        @DisplayName("si se cobró pero se perdió la respuesta, el pedido refleja solo lo cobrado")
        void respuestaDelCobroPerdida() throws Exception {
            String sesion = iniciar(PRODUCTO_10, 1, PRODUCTO_62, 2);
            pasarela.pagarConTarjeta(sesion);
            pasarela.simularCobroPerdido(sesion, 900, String.valueOf(PRODUCTO_10));

            consultarPago(sesion)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(9.00))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].nombre").value("Producto 62"));
            assertThat(pasarela.vecesCobrado(sesion)).isEqualTo(1);
        }

        @Test
        @DisplayName("consultar varias veces devuelve el mismo pedido y solo se cobra una vez")
        void consultasRepetidas() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            pasarela.pagarConTarjeta(sesion);

            consultarPago(sesion).andExpect(jsonPath("$.numeroPedido").value("P-000001"));
            consultarPago(sesion).andExpect(status().isOk()).andExpect(jsonPath("$.numeroPedido").value("P-000001"));
            assertThat(contar("pedidos")).isEqualTo(1);
            assertThat(pasarela.vecesCobrado(sesion)).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("Métodos que se cobran directamente (Bizum)")
    class Directos {

        @Test
        @DisplayName("ya llega cobrado: se registra todo lo pagado aunque algo se agotara entretanto")
        void bizum() throws Exception {
            String sesion = iniciar(PRODUCTO_10, 1, PRODUCTO_62, 2);
            pasarela.pagarConBizum(sesion);
            jdbc.update("UPDATE productos SET disponible = FALSE WHERE id = ?", PRODUCTO_62);

            consultarPago(sesion)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(11.00))
                    .andExpect(jsonPath("$.lineas", hasSize(2)))
                    .andExpect(jsonPath("$.metodoPago").value("BIZUM"));
            assertThat(pasarela.metadatoDelPago(sesion, "pedido")).isEqualTo("P-000001");
            assertThat(jdbc.queryForObject("SELECT monto FROM pagos", BigDecimal.class)).isEqualByComparingTo("11.00");
        }
    }

    @Nested
    @DisplayName("Avisos de la pasarela (webhook)")
    class Avisos {

        @Test
        @DisplayName("un aviso firmado registra el pedido aunque el cliente no vuelva a la web")
        void avisoRegistraElPedido() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            pasarela.pagarConTarjeta(sesion);

            aviso(sesion, PasarelaDePrueba.FIRMA_VALIDA).andExpect(status().isOk());
            assertThat(contar("pedidos")).isEqualTo(1);
            assertThat(pasarela.cobrado(sesion)).isEqualTo(1400);

            // Cuando el cliente vuelve, ve el mismo pedido
            consultarPago(sesion).andExpect(jsonPath("$.numeroPedido").value("P-000001"));
            assertThat(contar("pedidos")).isEqualTo(1);
        }

        @Test
        @DisplayName("un aviso repetido no crea otro pedido ni cobra dos veces")
        void avisoRepetido() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            pasarela.pagarConTarjeta(sesion);

            aviso(sesion, PasarelaDePrueba.FIRMA_VALIDA).andExpect(status().isOk());
            aviso(sesion, PasarelaDePrueba.FIRMA_VALIDA).andExpect(status().isOk());
            assertThat(contar("pedidos")).isEqualTo(1);
            assertThat(pasarela.vecesCobrado(sesion)).isEqualTo(1);
        }

        @Test
        @DisplayName("un aviso con firma falsa se rechaza (400) y no registra nada")
        void firmaFalsa() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            pasarela.pagarConTarjeta(sesion);

            aviso(sesion, "firma-inventada").andExpect(status().isBadRequest());
            assertThat(contar("pedidos")).isZero();
            assertThat(pasarela.cobrado(sesion)).isZero();
        }

        @Test
        @DisplayName("un aviso de un pago aún sin pagar no registra nada")
        void avisoSinPagar() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            aviso(sesion, PasarelaDePrueba.FIRMA_VALIDA).andExpect(status().isOk());
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("los avisos de una pasarela que no es la configurada no existen (404)")
        void otraPasarela() throws Exception {
            mvc.perform(post("/api/pagos/redsys/aviso").contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("Seguridad")
    class Seguridad {

        @Test
        @DisplayName("un pedido sin pago verificado por la pasarela NO se registra")
        void sinPagoVerificadoNoSeRegistra() throws Exception {
            // Antes cualquiera podía crear un pedido "PAGADO" llamando a la API sin pagar
            mvc.perform(post("/api/pedidos").contentType(MediaType.APPLICATION_JSON)
                            .header("Idempotency-Key", nuevaClave()).content(pedido(PRODUCTO_2, 1)))
                    .andExpect(status().is4xxClientError());
            String sesion = iniciar(PRODUCTO_2, 1);
            consultarPago(sesion).andExpect(status().isAccepted());
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("la misma clave con un pedido DISTINTO se rechaza (409) y no devuelve el pedido anterior")
        void mismaClaveContenidoDistinto() throws Exception {
            String clave = nuevaClave();
            enviarPedido(clave, pedido(PRODUCTO_2, 1)).andExpect(status().isOk());

            iniciarPago(clave, pedido(PRODUCTO_10, 5))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.codigoVerificacion").doesNotExist())
                    .andExpect(jsonPath("$.urlPago").doesNotExist());
        }

        @Test
        @DisplayName("un identificador de pago raro o desconocido responde 404")
        void identificadorRaro() throws Exception {
            mvc.perform(get("/api/pagos/cs_test_noexiste")).andExpect(status().isNotFound());
            mvc.perform(get("/api/pagos/a..b")).andExpect(status().isNotFound());
            mvc.perform(get("/api/pagos/" + "a".repeat(300))).andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("el justificante no incluye el teléfono del cliente")
        void sinTelefonoEnElJustificante() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            pasarela.pagarConTarjeta(sesion);
            consultarPago(sesion).andExpect(jsonPath("$.telefonoContacto").doesNotExist());
        }
    }
    @Nested
    @DisplayName("Tiempo límite para pagar (5 minutos)")
    class TiempoLimite {

        @Test
        @DisplayName("el cobro lleva el límite (5 min) y la pasarela lo cierra sola como mucho a los ~30 min")
        void limiteEnElCobro() throws Exception {
            reloj.ponerHoraMadrid("2026-11-06T13:00:20");
            String sesion = iniciar(PRODUCTO_2, 1);
            var datos = pasarela.datos(sesion);

            long ahora = reloj.instant().getEpochSecond();
            assertThat(Long.parseLong(datos.metadatos().get("limite"))).isEqualTo(ahora + 5 * 60);
            // Stripe no deja menos de 30 minutos: respaldo redondeado al minuto (13:31 hora de Madrid)
            assertThat(datos.caducaEn()).isEqualTo(java.time.Instant.parse("2026-11-06T12:31:00Z"));
            pedirCarta().andExpect(jsonPath("$.tiempoPagoMin").value(5));
        }

        @Test
        @DisplayName("pagado con tarjeta dentro de tiempo: se cobra aunque se confirme más tarde (aviso con retraso)")
        void dentroDeTiempo() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            reloj.ponerHoraMadrid("2026-11-06T13:04:30");
            pasarela.pagarConTarjeta(sesion);
            reloj.ponerHoraMadrid("2026-11-06T13:30:00");   // el aviso llega tarde

            consultarPago(sesion).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(14.00));
            assertThat(pasarela.cobrado(sesion)).isEqualTo(1400);
        }

        @Test
        @DisplayName("pagado con tarjeta fuera de tiempo: no se cobra nada (410) y se libera la retención")
        void fueraDeTiempo() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            reloj.ponerHoraMadrid("2026-11-06T13:07:00");   // 7 minutos después
            pasarela.pagarConTarjeta(sesion);

            consultarPago(sesion)
                    .andExpect(status().isGone())
                    .andExpect(jsonPath("$.detail").value(containsString("tiempo para pagar")))
                    .andExpect(jsonPath("$.detail").value(containsString("ningún cargo")));
            assertThat(pasarela.cancelado(sesion)).isTrue();
            assertThat(pasarela.cobrado(sesion)).isZero();
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("cobro cerrado al acabarse el tiempo: el cliente ya no puede pagar y no hay pedido")
        void cerradoPorTiempo() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            pasarela.caducar(sesion);                        // lo que hace CaducadorPagos a los 5 minutos
            pasarela.pagarConTarjeta(sesion);                // intenta pagar después: la pasarela no lo deja

            consultarPago(sesion).andExpect(status().isGone());
            assertThat(pasarela.caducadoPorTiempo(sesion)).isTrue();
            assertThat(pasarela.cobrado(sesion)).isZero();
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("cerrar un cobro ya pagado no hace nada")
        void cerrarPagado() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            pasarela.pagarConTarjeta(sesion);
            pasarela.caducar(sesion);

            consultarPago(sesion).andExpect(status().isOk());
            assertThat(pasarela.caducadoPorTiempo(sesion)).isFalse();
        }

        @Test
        @DisplayName("Bizum ya cobrado fuera de tiempo (si el cierre no llegó): se registra, porque ya está cobrado")
        void bizumFueraDeTiempo() throws Exception {
            String sesion = iniciar(PRODUCTO_2, 1);
            reloj.ponerHoraMadrid("2026-11-06T13:10:00");
            pasarela.pagarConBizum(sesion);

            consultarPago(sesion).andExpect(status().isOk()).andExpect(jsonPath("$.metodoPago").value("BIZUM"));
        }
    }
}
