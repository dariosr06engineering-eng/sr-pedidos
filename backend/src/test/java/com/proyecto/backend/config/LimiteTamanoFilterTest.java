package com.proyecto.backend.config;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Tamaño máximo del cuerpo de las peticiones")
class LimiteTamanoFilterTest {

    private final LimiteTamanoFilter filtro = new LimiteTamanoFilter(100);

    /** Cadena que lee el cuerpo entero, como hace Spring al convertir el JSON. */
    private static final FilterChain LEER_TODO = (req, res) -> req.getInputStream().readAllBytes();

    @Test
    @DisplayName("si declara un tamaño mayor que el límite: 413 sin leerlo")
    void contentLengthGrande() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/pagos");
        req.setContent(new byte[101]);
        MockHttpServletResponse res = new MockHttpServletResponse();

        filtro.doFilter(req, res, new MockFilterChain());

        assertThat(res.getStatus()).isEqualTo(413);
        assertThat(res.getContentAsString(StandardCharsets.UTF_8)).contains("demasiado grande");
    }

    @Test
    @DisplayName("si no declara tamaño, se corta al pasar del límite: 413")
    void sinContentLength() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/pagos") {
            @Override public long getContentLengthLong() { return -1; }
            @Override public int getContentLength() { return -1; }
        };
        req.setContent(new byte[500]);
        MockHttpServletResponse res = new MockHttpServletResponse();

        filtro.doFilter(req, res, LEER_TODO);

        assertThat(res.getStatus()).isEqualTo(413);
    }

    @Test
    @DisplayName("codificar letras de la URL (/%61pi/pagos = /api/pagos) no salta el límite")
    void rutaCodificada() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/%61pi/pagos");
        req.setContent(new byte[101]);
        MockHttpServletResponse res = new MockHttpServletResponse();

        filtro.doFilter(req, res, new MockFilterChain());

        assertThat(res.getStatus()).isEqualTo(413);
    }

    @Test
    @DisplayName("un cuerpo dentro del límite pasa sin problema")
    void dentroDelLimite() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/pagos");
        req.setContent(new byte[100]);
        MockHttpServletResponse res = new MockHttpServletResponse();

        filtro.doFilter(req, res, LEER_TODO);

        assertThat(res.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("fuera de /api (la web) no se aplica")
    void soloApi() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/otra-cosa");
        req.setContent(new byte[1000]);
        MockHttpServletResponse res = new MockHttpServletResponse();

        filtro.doFilter(req, res, new MockFilterChain());

        assertThat(res.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("los avisos firmados de la pasarela tienen su propio límite, mayor")
    void avisosDeLaPasarela() throws Exception {
        LimiteTamanoFilter conAvisos = new LimiteTamanoFilter(100, 1000);

        MockHttpServletRequest aviso = new MockHttpServletRequest("POST", "/api/pagos/stripe/aviso");
        aviso.setContent(new byte[900]);
        MockHttpServletResponse res = new MockHttpServletResponse();
        conAvisos.doFilter(aviso, res, LEER_TODO);
        assertThat(res.getStatus()).isEqualTo(200);

        MockHttpServletRequest grande = new MockHttpServletRequest("POST", "/api/pagos/stripe/aviso");
        grande.setContent(new byte[1001]);
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        conAvisos.doFilter(grande, res2, LEER_TODO);
        assertThat(res2.getStatus()).isEqualTo(413);

        // El resto de la API sigue con el límite general
        MockHttpServletRequest pago = new MockHttpServletRequest("POST", "/api/pagos");
        pago.setContent(new byte[900]);
        MockHttpServletResponse res3 = new MockHttpServletResponse();
        conAvisos.doFilter(pago, res3, LEER_TODO);
        assertThat(res3.getStatus()).isEqualTo(413);
    }
}
