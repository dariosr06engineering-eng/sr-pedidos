package com.proyecto.backend.support;

import io.zonky.test.db.AutoConfigureEmbeddedDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import static io.zonky.test.db.AutoConfigureEmbeddedDatabase.DatabaseProvider.ZONKY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Base de los tests de la API: arranca la aplicación completa contra una PostgreSQL 17
 * embebida (Flyway aplica todas las migraciones, así que la carta de ejemplo está cargada).
 * Antes de cada test se vacían los pedidos, se reinicia la numeración, se restaura la
 * configuración del local (pedidos activos, 45 min) y se pone el reloj a mediodía (13:00).
 *
 * El límite de peticiones se sube mucho aquí (los tests lanzan muchas seguidas); el
 * limitador tiene su propio test (LimitePeticionesFilterTest).
 */
@SpringBootTest(properties = {
        "app.limite.pedidos-por-minuto=100000",
        "app.limite.login-por-minuto=100000",
        "app.panel.usuario=" + ApiTestBase.PANEL_USUARIO,
        "app.panel.password=" + ApiTestBase.PANEL_PASSWORD,
        // El informe semanal no se lanza solo en los tests (InformeSemanalTest lo llama a mano)
        "app.informe.activo=false",
        // El cierre de jornada de las estadísticas tampoco (VentasTest lo llama a mano)
        "app.ventas.cierre-activo=false",
        // Pasarela de pago simulada (PasarelaDePrueba): los tests no usan Stripe ni internet
        "app.pago.pasarela=prueba",
        "app.informes.carpeta=target/informes-test"
})
@AutoConfigureMockMvc
@AutoConfigureEmbeddedDatabase(provider = ZONKY)
@Import(ApiTestBase.Config.class)
public abstract class ApiTestBase {

    // IDs de la carta (migración V2)
    protected static final int PRODUCTO_2 = 2;            // 14,00 €
    protected static final int PRODUCTO_10 = 10;      //  9,00 €
    protected static final int PRODUCTO_31 = 31;          //  6,50 € (producto de noche, solo noche)
    protected static final int PRODUCTO_50 = 50;      //  5,50 € (solo noche)
    protected static final int PRODUCTO_61 = 61;          //  2,00 €
    protected static final int PRODUCTO_62 = 62;             //  1,00 €
    protected static final int NO_EXISTE = 999;

    // Cuenta del panel solo para los tests
    protected static final String PANEL_USUARIO = "local-test";
    protected static final String PANEL_PASSWORD = "clave-de-prueba-123";

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        RelojDePrueba relojDePrueba() {
            return new RelojDePrueba();
        }

        @Bean
        PasarelaDePrueba pasarelaDePrueba(RelojDePrueba reloj) {
            return new PasarelaDePrueba(reloj);
        }
    }

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected RelojDePrueba reloj;
    @Autowired protected PasarelaDePrueba pasarela;

    @BeforeEach
    void estadoInicial() {
        jdbc.execute("DELETE FROM ventas_dia");      // sus productos se borran en cascada
        jdbc.execute("DELETE FROM pagos");
        jdbc.execute("DELETE FROM pedidos");          // líneas y tickets se borran en cascada
        jdbc.execute("DELETE FROM cobros_procesados");
        jdbc.execute("ALTER SEQUENCE pedidos_numero_seq RESTART WITH 1");
        jdbc.execute("UPDATE productos SET disponible = TRUE, abierto_hasta = NULL");
        jdbc.execute("UPDATE ingredientes SET disponible = TRUE");
        jdbc.execute("UPDATE categorias SET abierta_hasta = NULL, activa = TRUE");
        jdbc.execute("UPDATE configuracion_local SET pedidos_online_activos = TRUE, tiempo_espera_min = 45");
        jdbc.execute("DELETE FROM personal WHERE usuario <> '" + PANEL_USUARIO + "'");
        jdbc.execute("UPDATE personal SET activo = TRUE, rol = 'ADMIN'");
        reloj.ponerHoraMadrid("2026-11-06T13:00:00");
        pasarela.reiniciar();
    }

    // ---------- Ayudas ----------

    protected static String nuevaClave() {
        return UUID.randomUUID().toString();
    }

    /** Cuerpo de pedido válido con las líneas indicadas como pares (productoId, cantidad). */
    protected static String pedido(int... idYCantidad) {
        StringBuilder lineas = new StringBuilder();
        for (int i = 0; i < idYCantidad.length; i += 2) {
            if (i > 0) lineas.append(',');
            lineas.append("{\"productoId\":").append(idYCantidad[i])
                  .append(",\"cantidad\":").append(idYCantidad[i + 1]).append('}');
        }
        return "{\"nombre\":\"Cliente Test\",\"email\":\"test@ejemplo.com\",\"telefono\":\"600 000 000\","
                + "\"lineas\":[" + lineas + "]}";
    }

    /** Empieza el pago (POST /api/pagos): crea el cobro en la pasarela, sin guardar nada. */
    protected ResultActions iniciarPago(String clave, String cuerpo) throws Exception {
        return mvc.perform(post("/api/pagos")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", clave)
                .content(cuerpo));
    }

    /** Lo que hace la web al volver de la pasarela (GET /api/pagos/{sesion}). */
    protected ResultActions consultarPago(String sesion) throws Exception {
        return mvc.perform(get("/api/pagos/" + sesion));
    }

    /** Identificador del cobro devuelto al iniciar el pago. */
    protected static String sesionDe(ResultActions inicio) throws Exception {
        return JsonPath.read(inicio.andReturn().getResponse().getContentAsString(), "$.sesionId");
    }

    /**
     * Pedido completo como lo hace un cliente: inicia el pago, paga con tarjeta en la pasarela y
     * vuelve a la web. Devuelve la respuesta final (200 con el justificante), o la del inicio del
     * pago si este falla (400, 409, 413, 422, 503…).
     */
    protected ResultActions enviarPedido(String clave, String cuerpo) throws Exception {
        ResultActions inicio = iniciarPago(clave, cuerpo);
        if (inicio.andReturn().getResponse().getStatus() != 201) return inicio;
        String sesion = sesionDe(inicio);
        pasarela.pagarConTarjeta(sesion);
        return consultarPago(sesion);
    }

    /** Inicia sesión en el panel con la cuenta de prueba y devuelve la sesión. */
    protected org.springframework.mock.web.MockHttpSession iniciarSesion() throws Exception {
        return (org.springframework.mock.web.MockHttpSession) mvc.perform(post("/api/panel/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"" + PANEL_USUARIO + "\",\"password\":\"" + PANEL_PASSWORD + "\"}"))
                .andReturn().getRequest().getSession(false);
    }

    protected ResultActions pedirCarta() throws Exception {
        return mvc.perform(get("/api/carta"));
    }

    protected int contar(String tabla) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM " + tabla, Integer.class);
        return n == null ? 0 : n;
    }
}
