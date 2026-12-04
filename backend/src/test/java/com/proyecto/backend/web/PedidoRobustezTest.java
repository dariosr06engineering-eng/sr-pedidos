package com.proyecto.backend.web;

import com.proyecto.backend.model.ConfiguracionLocal;
import com.proyecto.backend.repository.ConfiguracionLocalRepository;
import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("Pedidos: validaciones, tamaño, concurrencia y fechas")
class PedidoRobustezTest extends ApiTestBase {

    private static String cuerpo(String nombre, String email, String telefono, String lineas) {
        return "{\"nombre\":" + nombre + ",\"email\":" + email + ",\"telefono\":" + telefono + ",\"lineas\":" + lineas + "}";
    }

    private static final String LINEA_OK = "[{\"productoId\":2,\"cantidad\":1}]";

    @Nested
    @DisplayName("Datos no válidos (400) sin guardar nada")
    class Validacion {

        @Test
        @DisplayName("una línea vacía (null) en la cesta")
        void lineaNull() throws Exception {
            enviarPedido(nuevaClave(), cuerpo("\"X\"", "\"x@ejemplo.com\"", "null", "[null]"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campos.lineas").exists());
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("más de 50 líneas")
        void demasiadasLineas() throws Exception {
            StringBuilder l = new StringBuilder("[");
            for (int i = 0; i < 51; i++) l.append(i > 0 ? "," : "").append("{\"productoId\":2,\"cantidad\":1}");
            enviarPedido(nuevaClave(), cuerpo("\"X\"", "\"x@ejemplo.com\"", "null", l + "]"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("nombre de más de 100 caracteres")
        void nombreLargo() throws Exception {
            enviarPedido(nuevaClave(), cuerpo("\"" + "a".repeat(101) + "\"", "\"x@ejemplo.com\"", "null", LINEA_OK))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campos.nombre").exists());
        }

        @Test
        @DisplayName("nombre con saltos de línea o caracteres de control (irían al ticket impreso)")
        void nombreConControl() throws Exception {
            enviarPedido(nuevaClave(), cuerpo("\"Ana\\nGarcía\"", "\"x@ejemplo.com\"", "null", LINEA_OK))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campos.nombre").exists());
            enviarPedido(nuevaClave(), cuerpo("\"Ana\\u001bp\"", "\"x@ejemplo.com\"", "null", LINEA_OK))
                    .andExpect(status().isBadRequest());
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("nombre o email con caracteres Unicode invisibles o de control (U+202E, U+0085, U+2028…)")
        void caracteresUnicodeInvisibles() throws Exception {
            // U+202E da la vuelta al texto; U+200B es un espacio de ancho cero; U+0085 y U+2028 son saltos de línea
            for (String nombre : List.of("\"Ana\\u202Eaicra\"", "\"Ana\\u200BGarcía\"", "\"Ana\\u0085García\"", "\"Ana\\u2028García\"")) {
                enviarPedido(nuevaClave(), cuerpo(nombre, "\"x@ejemplo.com\"", "null", LINEA_OK))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.campos.nombre").exists());
            }
            enviarPedido(nuevaClave(), cuerpo("\"Ana\"", "\"an\\u202Ea@ejemplo.com\"", "null", LINEA_OK))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campos.email").exists());
            assertThat(contar("pedidos")).isZero();
        }

        @Test
        @DisplayName("un nombre normal con tildes y eñes se acepta")
        void nombreConTildes() throws Exception {
            enviarPedido(nuevaClave(), cuerpo("\"María Peña Ibáñez\"", "\"x@ejemplo.com\"", "null", LINEA_OK))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("email de más de 150 caracteres")
        void emailLargo() throws Exception {
            enviarPedido(nuevaClave(), cuerpo("\"X\"", "\"" + "a".repeat(140) + "@ejemplo.com\"", "null", LINEA_OK))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campos.email").exists());
        }

        @Test
        @DisplayName("teléfono de más de 20 caracteres")
        void telefonoLargo() throws Exception {
            enviarPedido(nuevaClave(), cuerpo("\"X\"", "\"x@ejemplo.com\"", "\"" + "6".repeat(21) + "\"", LINEA_OK))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.campos.telefono").exists());
        }
    }

    @Test
    @DisplayName("una petición de más de 10 000 bytes se rechaza (413) sin guardar nada")
    void peticionDemasiadoGrande() throws Exception {
        enviarPedido(nuevaClave(), cuerpo("\"" + "a".repeat(20_000) + "\"", "\"x@ejemplo.com\"", "null", LINEA_OK))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.detail").value("La petición es demasiado grande."));
        assertThat(contar("pedidos")).isZero();
    }

    @Test
    @DisplayName("doble clic: dos peticiones simultáneas con la misma clave crean UN solo pedido")
    void mismaClaveALaVez() throws Exception {
        String clave = nuevaClave();
        String c = pedido(PRODUCTO_2, 1);
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            Callable<String> enviar = () -> enviarPedido(clave, c).andReturn().getResponse().getContentAsString();
            List<Future<String>> r = hilos.invokeAll(List.of(enviar, enviar));
            assertThat(r.get(0).get()).contains("\"numeroPedido\":\"P-");
            assertThat(r.get(1).get()).contains("\"numeroPedido\":\"P-");
        } finally {
            hilos.shutdownNow();
        }
        assertThat(contar("pedidos")).isEqualTo(1);
        assertThat(contar("pagos")).isEqualTo(1);
    }

    @Test
    @DisplayName("la fecha del pago es la del reloj de la aplicación, igual que la del pedido")
    void fechaDePago() throws Exception {
        reloj.ponerHoraMadrid("2026-11-06T21:15:00");
        enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject(
                "SELECT to_char(fecha_pago AT TIME ZONE 'Europe/Madrid', 'YYYY-MM-DD HH24:MI') FROM pagos", String.class))
                .isEqualTo("2026-11-06 21:15");
    }

    @Autowired ConfiguracionLocalRepository configuracion;
    @Autowired TransactionTemplate tx;

    @Test
    @DisplayName("dos cambios de configuración a la vez no se pisan (solo se guarda lo que cambia)")
    void configuracionSinPisarse() throws Exception {
        tx.executeWithoutResult(s -> {
            ConfiguracionLocal c = configuracion.findById(ConfiguracionLocal.ID).orElseThrow();
            // Mientras esta "tablet" edita, otra desactiva los pedidos y lo guarda
            Thread otra = new Thread(() -> jdbc.update("UPDATE configuracion_local SET pedidos_online_activos = FALSE"));
            otra.start();
            try { otra.join(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            c.setTiempoEsperaMin(60);
        });
        assertThat(jdbc.queryForObject("SELECT pedidos_online_activos FROM configuracion_local", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT tiempo_espera_min FROM configuracion_local", Integer.class)).isEqualTo(60);
    }
}
