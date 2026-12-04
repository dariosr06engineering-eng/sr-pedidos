package com.proyecto.backend.web;

import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("API de pedidos: pago con la pasarela (/api/pagos)")
class PedidoApiTest extends ApiTestBase {

    @Nested
    @DisplayName("Pedido pagado correcto")
    class PedidoCorrecto {

        @Test
        @DisplayName("devuelve el justificante con nº de pedido y código de recogida de 4 dígitos")
        void devuelveJustificante() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1, PRODUCTO_61, 2))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.numeroPedido").value("P-000001"))
                    .andExpect(jsonPath("$.codigoVerificacion").value(matchesPattern("^[0-9]{4}$")))
                    .andExpect(jsonPath("$.estado").value("PAGADO"))
                    .andExpect(jsonPath("$.total").value(18.00))
                    .andExpect(jsonPath("$.lineas", hasSize(2)))
                    .andExpect(jsonPath("$.productosNoIncluidos", empty()));
        }

        @Test
        @DisplayName("guarda en una sola operación el pedido, sus líneas, el pago y el ticket de impresión")
        void guardaTodo() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1, PRODUCTO_61, 2)).andExpect(status().isOk());

            assertThat(contar("pedidos")).isEqualTo(1);
            assertThat(contar("detalles_pedido")).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT estado FROM pedidos", String.class)).isEqualTo("PAGADO");
            assertThat(jdbc.queryForObject("SELECT estado FROM pagos", String.class)).isEqualTo("COMPLETADO");
            assertThat(jdbc.queryForObject("SELECT monto FROM pagos", BigDecimal.class)).isEqualByComparingTo("18.00");
            assertThat(jdbc.queryForObject("SELECT estado_impresion FROM tickets_impresion", String.class)).isEqualTo("PENDIENTE");
        }

        @Test
        @DisplayName("el importe lo calcula el servidor: un precio enviado por el navegador se ignora")
        void precioDelServidor() throws Exception {
            String cuerpoTrampa = "{\"nombre\":\"X\",\"email\":\"x@ejemplo.com\",\"total\":0.01,"
                    + "\"lineas\":[{\"productoId\":" + PRODUCTO_2 + ",\"cantidad\":1,\"precioUnitario\":0.01}]}";
            enviarPedido(nuevaClave(), cuerpoTrampa)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(14.00));
        }

        @Test
        @DisplayName("si el mismo producto llega repetido, se agrupa en una sola línea")
        void agrupaRepetidos() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_10, 1, PRODUCTO_10, 2))
                    .andExpect(jsonPath("$.lineas", hasSize(1)))
                    .andExpect(jsonPath("$.lineas[0].cantidad").value(3))
                    .andExpect(jsonPath("$.total").value(27.00));
        }

        @Test
        @DisplayName("los pedidos se numeran de forma consecutiva")
        void numeracionConsecutiva() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(jsonPath("$.numeroPedido").value("P-000001"));
            enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(jsonPath("$.numeroPedido").value("P-000002"));
        }

        @Test
        @DisplayName("guarda el nombre y el precio del producto en el momento de la compra")
        void guardaHistorico() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1)).andExpect(status().isOk());
            jdbc.update("UPDATE productos SET nombre = 'Producto 2 nuevo', precio_unitario = 99 WHERE id = ?", PRODUCTO_2);
            try {
                assertThat(jdbc.queryForObject("SELECT nombre_producto_historico FROM detalles_pedido", String.class))
                        .isEqualTo("Producto 2");
                assertThat(jdbc.queryForObject("SELECT precio_unitario_historico FROM detalles_pedido", BigDecimal.class))
                        .isEqualByComparingTo("14.00");
            } finally {
                jdbc.update("UPDATE productos SET nombre = 'Producto 2', precio_unitario = 14.00 WHERE id = ?", PRODUCTO_2);
            }
        }
    }

    @Nested
    @DisplayName("Sin duplicados (Idempotency-Key)")
    class Idempotencia {

        @Test
        @DisplayName("repetir la misma petición devuelve el mismo pedido y no crea otro")
        void mismaClaveMismoPedido() throws Exception {
            String clave = nuevaClave();
            String cuerpo = pedido(PRODUCTO_2, 1);

            enviarPedido(clave, cuerpo).andExpect(status().isOk())
                    .andExpect(jsonPath("$.numeroPedido").value("P-000001"));
            enviarPedido(clave, cuerpo).andExpect(status().isOk())
                    .andExpect(jsonPath("$.numeroPedido").value("P-000001"));

            assertThat(contar("pedidos")).isEqualTo(1);
            assertThat(contar("pagos")).isEqualTo(1);
        }

        @Test
        @DisplayName("sin la cabecera Idempotency-Key se rechaza (400) y no se guarda nada")
        void sinClave() throws Exception {
            mvc.perform(post("/api/pagos").contentType(MediaType.APPLICATION_JSON).content(pedido(PRODUCTO_2, 1)))
                    .andExpect(status().isBadRequest());
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("una clave que no es un UUID se rechaza (400)")
        void claveInvalida() throws Exception {
            enviarPedido("no-soy-un-uuid", pedido(PRODUCTO_2, 1)).andExpect(status().isBadRequest());
            assertThat(contar("pedidos")).isZero();
        }
    }

    @Nested
    @DisplayName("Productos agotados o fuera de horario")
    class NoDisponibles {

        @Test
        @DisplayName("un producto que no existe no se cobra y se informa como AGOTADO")
        void productoInexistente() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_10, 1, NO_EXISTE, 3))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(9.00))
                    .andExpect(jsonPath("$.lineas", hasSize(1)))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].productoId").value(NO_EXISTE))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("AGOTADO"));
        }

        @Test
        @DisplayName("un producto marcado como no disponible no se cobra (AGOTADO)")
        void productoAgotado() throws Exception {
            jdbc.update("UPDATE productos SET disponible = FALSE WHERE id = ?", PRODUCTO_62);
            enviarPedido(nuevaClave(), pedido(PRODUCTO_10, 1, PRODUCTO_62, 2))
                    .andExpect(jsonPath("$.total").value(9.00))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].nombre").value("Producto 62"))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("AGOTADO"));
        }

        @Test
        @DisplayName("un producto de una sección desactivada no sale en la carta ni se cobra (AGOTADO)")
        void seccionDesactivada() throws Exception {
            jdbc.update("UPDATE categorias SET activa = FALSE WHERE id = (SELECT categoria_id FROM productos WHERE id = ?)", PRODUCTO_62);
            pedirCarta().andExpect(jsonPath("$.categorias[*].productos[?(@.id == " + PRODUCTO_62 + ")]", empty()));
            enviarPedido(nuevaClave(), pedido(PRODUCTO_10, 1, PRODUCTO_62, 2))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(9.00))
                    .andExpect(jsonPath("$.lineas", hasSize(1)))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].nombre").value("Producto 62"))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("AGOTADO"));
        }

        @Test
        @DisplayName("un producto de noche a mediodía no se cobra (SOLO_NOCHE)")
        void productoNocheDeDia() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_10, 1, PRODUCTO_31, 1))
                    .andExpect(jsonPath("$.total").value(9.00))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].nombre").value("Producto 31"))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("SOLO_NOCHE"));
        }

        @Test
        @DisplayName("un producto de tarde a mediodía no se cobra (FUERA_DE_HORARIO); uno de mañana sí")
        void productoDeTardeAMediodia() throws Exception {
            enviarPedido(nuevaClave(), pedido(70, 1, 80, 1))      // Producto 70 (mañana, 2,50 €) y 80 (tarde)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(2.50))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].nombre").value("Producto 80"))
                    .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("FUERA_DE_HORARIO"));
        }

        @Test
        @DisplayName("un producto de noche a las 21:00 sí se incluye y se cobra")
        void productoNocheDeNoche() throws Exception {
            reloj.ponerHoraMadrid("2026-11-06T21:00:00");
            enviarPedido(nuevaClave(), pedido(PRODUCTO_31, 1, PRODUCTO_50, 1))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(12.00))
                    .andExpect(jsonPath("$.productosNoIncluidos", empty()));
        }

        @Test
        @DisplayName("lo no incluido queda guardado: al repetir la petición sigue apareciendo")
        void noIncluidosGuardados() throws Exception {
            String clave = nuevaClave();
            String cuerpo = pedido(PRODUCTO_10, 1, PRODUCTO_31, 1);
            enviarPedido(clave, cuerpo).andExpect(status().isOk());
            enviarPedido(clave, cuerpo)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.productosNoIncluidos[0].motivo").value("SOLO_NOCHE"));
        }

        @Test
        @DisplayName("si no queda nada que se pueda pedir: 422, no se guarda nada y no se gasta número")
        void nadaDisponible() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_31, 1, NO_EXISTE, 1))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.detail").value(containsString("No se ha realizado ningún cargo")));

            assertThat(contar("pedidos")).isZero();
            assertThat(contar("pagos")).isZero();
            enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(jsonPath("$.numeroPedido").value("P-000001"));
        }
    }

    @Nested
    @DisplayName("Datos no válidos (400)")
    class Validacion {

        @Test
        @DisplayName("email con formato incorrecto")
        void emailInvalido() throws Exception {
            enviarPedido(nuevaClave(), "{\"nombre\":\"X\",\"email\":\"no-es-email\",\"lineas\":[{\"productoId\":2,\"cantidad\":1}]}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campos.email").exists());
        }

        @Test
        @DisplayName("nombre vacío")
        void nombreVacio() throws Exception {
            enviarPedido(nuevaClave(), "{\"nombre\":\"  \",\"email\":\"x@ejemplo.com\",\"lineas\":[{\"productoId\":2,\"cantidad\":1}]}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campos.nombre").exists());
        }

        @Test
        @DisplayName("cesta vacía")
        void cestaVacia() throws Exception {
            enviarPedido(nuevaClave(), "{\"nombre\":\"X\",\"email\":\"x@ejemplo.com\",\"lineas\":[]}")
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("cantidad 0 o mayor que 99")
        void cantidadFueraDeRango() throws Exception {
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 0)).andExpect(status().isBadRequest());
            enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 100)).andExpect(status().isBadRequest());
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("teléfono con letras")
        void telefonoInvalido() throws Exception {
            enviarPedido(nuevaClave(), "{\"nombre\":\"X\",\"email\":\"x@ejemplo.com\",\"telefono\":\"llámame\",\"lineas\":[{\"productoId\":2,\"cantidad\":1}]}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campos.telefono").exists());
        }

        @Test
        @DisplayName("JSON mal formado")
        void jsonRoto() throws Exception {
            enviarPedido(nuevaClave(), "{esto no es json").andExpect(status().isBadRequest());
        }
    }

    @Nested
    @DisplayName("CORS: quién puede llamar a la API desde el navegador")
    class Cors {

        @Test
        @DisplayName("la web en localhost:5500 puede iniciar pagos")
        void origenPermitido() throws Exception {
            mvc.perform(options("/api/pagos")
                            .header("Origin", "http://localhost:5500")
                            .header("Access-Control-Request-Method", "POST")
                            .header("Access-Control-Request-Headers", "content-type,idempotency-key"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5500"));
        }

        @Test
        @DisplayName("otra web cualquiera no puede")
        void origenNoPermitido() throws Exception {
            mvc.perform(options("/api/pagos")
                            .header("Origin", "https://web-maliciosa.example")
                            .header("Access-Control-Request-Method", "POST"))
                    .andExpect(status().isForbidden());
        }
    }
}
