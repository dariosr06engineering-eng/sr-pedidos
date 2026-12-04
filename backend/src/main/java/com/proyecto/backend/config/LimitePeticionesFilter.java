package com.proyecto.backend.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Límite de peticiones por IP (protección contra bots, contra adivinar la contraseña del panel
 * y, con la pasarela real, contra quien use el pago para probar tarjetas robadas).
 * Ventana deslizante de 1 minuto, en memoria.
 *
 *  - POST /api/pagos            → app.limite.pedidos-por-minuto         (por defecto 10)
 *  - GET  /api/pagos/{sesion}   → app.limite.consultas-pago-por-minuto  (por defecto 120: al volver de
 *                                 pagar la web consulta cada segundo y medio hasta que se confirma)
 *  - GET  /api/pedidos/{token}  → app.limite.consultas-pago-por-minuto  (enlace «Mi pedido»; cuenta aparte)
 *  - POST /api/panel/login      → app.limite.login-por-minuto           (por defecto 5)
 *
 * La ruta se compara YA DECODIFICADA (igual que la ve Spring MVC): así "/api/%70agos"
 * cuenta como "/api/pagos" y no se puede saltar el límite codificando letras.
 *
 * Al superarlo responde 429. Si en producción hay un proxy delante (Nginx, Caddy…), configurar
 * server.forward-headers-strategy para que la IP sea la del cliente y no la del proxy.
 */
public class LimitePeticionesFilter extends OncePerRequestFilter {

    static final long VENTANA_MS = 60_000;
    /** Cada cuántas peticiones limitadas se borran de memoria las IPs que ya no cuentan. */
    private static final int LIMPIAR_CADA = 500;
    private static final UrlPathHelper RUTAS = UrlPathHelper.defaultInstance;

    private final int pedidosPorMinuto;
    private final int loginPorMinuto;
    private final int consultasPorMinuto;
    private final Clock clock;
    private final Map<String, Deque<Long>> accesos = new ConcurrentHashMap<>();
    private final AtomicInteger peticiones = new AtomicInteger();

    public LimitePeticionesFilter(int pedidosPorMinuto, int loginPorMinuto, Clock clock) {
        this(pedidosPorMinuto, loginPorMinuto, 120, clock);
    }

    public LimitePeticionesFilter(int pedidosPorMinuto, int loginPorMinuto, int consultasPorMinuto, Clock clock) {
        this.pedidosPorMinuto = pedidosPorMinuto;
        this.loginPorMinuto = loginPorMinuto;
        this.consultasPorMinuto = consultasPorMinuto;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String tipo = tipoLimitado(req);
        if (tipo != null) {
            int limite = switch (tipo) {
                case "pedidos" -> pedidosPorMinuto;
                case "consultas", "mipedido" -> consultasPorMinuto;
                default -> loginPorMinuto;
            };
            if (!permitir(tipo + "|" + req.getRemoteAddr(), limite)) {
                res.setHeader("Retry-After", "60");
                Respuestas.problema(res, HttpStatus.TOO_MANY_REQUESTS,
                        "Demasiados intentos seguidos. Espera un minuto y vuelve a intentarlo.");
                return;
            }
        }
        chain.doFilter(req, res);
    }

    /** "pedidos", "consultas", "mipedido", "login" o null si la petición no está limitada. */
    static String tipoLimitado(HttpServletRequest req) {
        String ruta = RUTAS.getPathWithinApplication(req);   // decodificada y sin ";parámetros"
        if (ruta.endsWith("/") && ruta.length() > 1) ruta = ruta.substring(0, ruta.length() - 1);
        if ("GET".equals(req.getMethod())) {
            if (ruta.startsWith("/api/pagos/") && ruta.indexOf('/', "/api/pagos/".length()) < 0) return "consultas";
            if (ruta.startsWith("/api/pedidos/") && ruta.indexOf('/', "/api/pedidos/".length()) < 0) return "mipedido";
            return null;
        }
        if (!"POST".equals(req.getMethod())) return null;
        if (ruta.equals("/api/pagos")) return "pedidos";
        if (ruta.equals("/api/panel/login")) return "login";
        return null;
    }

    /** true si la petición entra dentro del límite (y la cuenta). */
    boolean permitir(String clave, int limite) {
        long ahora = clock.millis();
        Deque<Long> marcas = accesos.computeIfAbsent(clave, k -> new ArrayDeque<>());
        boolean dentro;
        synchronized (marcas) {
            while (!marcas.isEmpty() && ahora - marcas.peekFirst() >= VENTANA_MS) marcas.pollFirst();
            dentro = marcas.size() < limite;
            if (dentro) marcas.addLast(ahora);
        }
        if (peticiones.incrementAndGet() % LIMPIAR_CADA == 0) limpiar(ahora);
        return dentro;
    }

    /** Olvida las claves cuya última petición ya quedó fuera de la ventana. */
    void limpiar(long ahora) {
        accesos.entrySet().removeIf(e -> {
            Deque<Long> marcas = e.getValue();
            synchronized (marcas) {
                Long ultima = marcas.peekLast();
                return ultima == null || ahora - ultima >= VENTANA_MS;
            }
        });
    }

    /** Número de claves (IP + tipo) que hay en memoria. Para los tests. */
    int clavesEnMemoria() {
        return accesos.size();
    }
}
