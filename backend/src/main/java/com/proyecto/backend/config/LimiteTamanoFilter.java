package com.proyecto.backend.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Tamaño máximo del cuerpo de las peticiones a la API (app.limite.cuerpo-max-bytes, por
 * defecto 10 000 bytes; un pedido normal ocupa menos de 1 000). Los avisos firmados de la pasarela
 * de pago tienen su propio límite (app.limite.aviso-max-bytes, por defecto 256 KB).
 *
 * Sin este límite, el servidor leería en memoria cuerpos de muchos megas antes de que la
 * validación (@Size) los rechazara. Si la petición dice su tamaño (Content-Length) se rechaza
 * al momento; si no lo dice, se corta la lectura en cuanto lo supera. En ambos casos: 413.
 */
public class LimiteTamanoFilter extends OncePerRequestFilter {

    static final String MENSAJE = "La petición es demasiado grande.";

    private static final org.springframework.web.util.UrlPathHelper RUTAS =
            org.springframework.web.util.UrlPathHelper.defaultInstance;

    private final long maxBytes;
    /** Límite de los avisos de la pasarela de pago (sus eventos ocupan más que un pedido). */
    private final long maxBytesAvisos;

    public LimiteTamanoFilter(long maxBytes) {
        this(maxBytes, maxBytes);
    }

    public LimiteTamanoFilter(long maxBytes, long maxBytesAvisos) {
        this.maxBytes = maxBytes;
        this.maxBytesAvisos = maxBytesAvisos;
    }

    /** Límite que se aplica a esta petición: el de los avisos de la pasarela o el general. */
    long limitePara(HttpServletRequest req) {
        String ruta = RUTAS.getPathWithinApplication(req);   // decodificada, como la ve Spring MVC
        return ruta.matches("^/api/pagos/[^/]+/aviso/?$") ? maxBytesAvisos : maxBytes;
    }

    /**
     * Solo la API. La ruta se compara YA DECODIFICADA (como la ve Spring MVC): con getRequestURI()
     * "/%61pi/pagos" no empezaba por "/api/" pero llegaba igual al controlador, sin límite de tamaño.
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return !RUTAS.getPathWithinApplication(req).startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        long maxBytes = limitePara(req);
        if (req.getContentLengthLong() > maxBytes) {
            Respuestas.problema(res, HttpStatus.PAYLOAD_TOO_LARGE, MENSAJE);
            return;
        }
        try {
            chain.doFilter(new Limitada(req, maxBytes), res);
        } catch (Exception e) {
            if (contiene(e, CuerpoDemasiadoGrande.class) && !res.isCommitted()) {
                res.reset();
                Respuestas.problema(res, HttpStatus.PAYLOAD_TOO_LARGE, MENSAJE);
                return;
            }
            throw e;
        }
    }

    private static boolean contiene(Throwable t, Class<? extends Throwable> tipo) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (tipo.isInstance(c)) return true;
        }
        return false;
    }

    /** Se lanza al pasar del límite mientras se lee un cuerpo sin Content-Length. */
    public static class CuerpoDemasiadoGrande extends IOException {
        CuerpoDemasiadoGrande() { super(MENSAJE); }
    }

    /** Petición cuyo cuerpo no se puede leer más allá de maxBytes. */
    private static class Limitada extends HttpServletRequestWrapper {
        private final long maxBytes;
        private ServletInputStream entrada;

        Limitada(HttpServletRequest req, long maxBytes) {
            super(req);
            this.maxBytes = maxBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (entrada == null) entrada = new Contada(super.getInputStream(), maxBytes);
            return entrada;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            String cs = getCharacterEncoding() != null ? getCharacterEncoding() : StandardCharsets.UTF_8.name();
            return new BufferedReader(new InputStreamReader(getInputStream(), cs));
        }
    }

    private static class Contada extends ServletInputStream {
        private final ServletInputStream origen;
        private final long maxBytes;
        private long leidos;

        Contada(ServletInputStream origen, long maxBytes) {
            this.origen = origen;
            this.maxBytes = maxBytes;
        }

        private void sumar(long n) throws IOException {
            if (n > 0 && (leidos += n) > maxBytes) throw new CuerpoDemasiadoGrande();
        }

        @Override public int read() throws IOException {
            int b = origen.read();
            if (b != -1) sumar(1);
            return b;
        }

        @Override public int read(byte[] buf, int off, int len) throws IOException {
            int n = origen.read(buf, off, len);
            sumar(n);
            return n;
        }

        @Override public boolean isFinished() { return origen.isFinished(); }
        @Override public boolean isReady() { return origen.isReady(); }
        @Override public void setReadListener(ReadListener l) { origen.setReadListener(l); }
    }
}
