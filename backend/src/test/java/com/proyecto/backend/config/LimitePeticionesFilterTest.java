package com.proyecto.backend.config;

import com.proyecto.backend.support.RelojDePrueba;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Límite de peticiones por IP")
class LimitePeticionesFilterTest {

    @Test
    @DisplayName("deja pasar hasta el límite por minuto y bloquea el siguiente")
    void bloqueaAlSuperarElLimite() {
        RelojDePrueba reloj = new RelojDePrueba();
        reloj.ponerHoraMadrid("2026-11-06T13:00:00");
        LimitePeticionesFilter filtro = new LimitePeticionesFilter(3, 3, reloj);

        assertThat(filtro.permitir("ip-1", 3)).isTrue();
        assertThat(filtro.permitir("ip-1", 3)).isTrue();
        assertThat(filtro.permitir("ip-1", 3)).isTrue();
        assertThat(filtro.permitir("ip-1", 3)).isFalse();
    }

    @Test
    @DisplayName("cada IP tiene su propio contador")
    void porIp() {
        RelojDePrueba reloj = new RelojDePrueba();
        reloj.ponerHoraMadrid("2026-11-06T13:00:00");
        LimitePeticionesFilter filtro = new LimitePeticionesFilter(1, 1, reloj);

        assertThat(filtro.permitir("ip-1", 1)).isTrue();
        assertThat(filtro.permitir("ip-1", 1)).isFalse();
        assertThat(filtro.permitir("ip-2", 1)).isTrue();
    }

    @Test
    @DisplayName("pasado un minuto se vuelve a permitir")
    void ventanaDeUnMinuto() {
        RelojDePrueba reloj = new RelojDePrueba();
        reloj.ponerHoraMadrid("2026-11-06T13:00:00");
        LimitePeticionesFilter filtro = new LimitePeticionesFilter(1, 1, reloj);

        assertThat(filtro.permitir("ip-1", 1)).isTrue();
        reloj.ponerHoraMadrid("2026-11-06T13:00:59");
        assertThat(filtro.permitir("ip-1", 1)).isFalse();
        reloj.ponerHoraMadrid("2026-11-06T13:01:00");
        assertThat(filtro.permitir("ip-1", 1)).isTrue();
    }

    /** Envía una petición por el filtro y devuelve el código de respuesta (200 si la deja pasar). */
    private static int enviar(LimitePeticionesFilter filtro, String metodo, String uri, String ip) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(metodo, uri);
        req.setRemoteAddr(ip);
        MockHttpServletResponse res = new MockHttpServletResponse();
        filtro.doFilter(req, res, new MockFilterChain());
        return res.getStatus();
    }

    @Test
    @DisplayName("codificar letras de la URL (%70 = p) no salta el límite de pagos")
    void rutaCodificadaCuentaIgual() throws Exception {
        RelojDePrueba reloj = new RelojDePrueba();
        LimitePeticionesFilter filtro = new LimitePeticionesFilter(2, 2, reloj);

        assertThat(enviar(filtro, "POST", "/api/pagos", "1.2.3.4")).isEqualTo(200);
        assertThat(enviar(filtro, "POST", "/api/%70agos", "1.2.3.4")).isEqualTo(200);
        assertThat(enviar(filtro, "POST", "/api/%70%61gos", "1.2.3.4")).isEqualTo(429);
        assertThat(enviar(filtro, "POST", "/api/pagos/", "1.2.3.4")).isEqualTo(429);
    }

    @Test
    @DisplayName("codificar letras del login tampoco salta el límite de intentos")
    void loginCodificado() throws Exception {
        LimitePeticionesFilter filtro = new LimitePeticionesFilter(10, 1, new RelojDePrueba());

        assertThat(enviar(filtro, "POST", "/api/panel/login", "5.6.7.8")).isEqualTo(200);
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/panel/%6Cogin");
        req.setRemoteAddr("5.6.7.8");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filtro.doFilter(req, res, new MockFilterChain());
        assertThat(res.getStatus()).isEqualTo(429);
        assertThat(res.getHeader("Retry-After")).isEqualTo("60");
        assertThat(res.getContentAsString()).contains("Demasiados intentos");
    }

    @Test
    @DisplayName("las consultas (GET) y otras rutas no tienen límite")
    void soloPostLimitados() throws Exception {
        LimitePeticionesFilter filtro = new LimitePeticionesFilter(1, 1, new RelojDePrueba());
        for (int i = 0; i < 5; i++) {
            assertThat(enviar(filtro, "GET", "/api/carta", "9.9.9.9")).isEqualTo(200);
            assertThat(enviar(filtro, "POST", "/api/panel/logout", "9.9.9.9")).isEqualTo(200);
        }
    }

    @Test
    @DisplayName("las IPs que ya no cuentan se borran de la memoria")
    void limpiaMemoria() {
        RelojDePrueba reloj = new RelojDePrueba();
        reloj.ponerHoraMadrid("2026-11-06T13:00:00");
        LimitePeticionesFilter filtro = new LimitePeticionesFilter(10, 10, reloj);
        for (int i = 0; i < 300; i++) filtro.permitir("pedidos|10.0.0." + i, 10);
        assertThat(filtro.clavesEnMemoria()).isEqualTo(300);

        reloj.ponerHoraMadrid("2026-11-06T13:02:00");          // ya pasó la ventana de 1 minuto
        filtro.permitir("pedidos|10.0.1.1", 10);
        filtro.limpiar(reloj.millis());
        assertThat(filtro.clavesEnMemoria()).isEqualTo(1);     // solo queda la IP reciente
    }

    @Test
    @DisplayName("la limpieza se hace sola cada cierto número de peticiones")
    void limpiezaAutomatica() {
        RelojDePrueba reloj = new RelojDePrueba();
        reloj.ponerHoraMadrid("2026-11-06T13:00:00");
        LimitePeticionesFilter filtro = new LimitePeticionesFilter(10, 10, reloj);
        for (int i = 0; i < 499; i++) filtro.permitir("pedidos|10.0.0." + i, 10);
        reloj.ponerHoraMadrid("2026-11-06T13:05:00");
        filtro.permitir("pedidos|10.9.9.9", 10);                // petición nº 500: limpia
        assertThat(filtro.clavesEnMemoria()).isEqualTo(1);
    }

    @Test
    @DisplayName("comprobar un pago al volver de la pasarela tiene su propio límite")
    void consultasDePago() throws Exception {
        LimitePeticionesFilter filtro = new LimitePeticionesFilter(1, 1, 2, new RelojDePrueba());

        assertThat(enviar(filtro, "GET", "/api/pagos/cs_test_1", "9.9.9.9")).isEqualTo(200);
        assertThat(enviar(filtro, "GET", "/api/pagos/cs_test_2", "9.9.9.9")).isEqualTo(200);
        assertThat(enviar(filtro, "GET", "/api/pagos/cs_test_3", "9.9.9.9")).isEqualTo(429);
        // No afecta a iniciar un pago ni a la carta
        assertThat(enviar(filtro, "POST", "/api/pagos", "9.9.9.9")).isEqualTo(200);
        assertThat(enviar(filtro, "GET", "/api/carta", "9.9.9.9")).isEqualTo(200);
        // Los avisos de la pasarela no se limitan por IP (van firmados)
        assertThat(enviar(filtro, "POST", "/api/pagos/stripe/aviso", "9.9.9.9")).isEqualTo(200);
        assertThat(enviar(filtro, "POST", "/api/pagos/stripe/aviso", "9.9.9.9")).isEqualTo(200);
    }
}
