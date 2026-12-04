package com.proyecto.backend.web;

import org.springframework.security.access.AccessDeniedException;
import com.proyecto.backend.service.PersonalService;
import com.proyecto.backend.model.Personal;
import com.proyecto.backend.dto.PanelDtos.*;
import com.proyecto.backend.service.ConfiguracionService;
import com.proyecto.backend.service.PanelService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * API del panel del personal. Todo excepto /login y /sesion exige haber iniciado sesión
 * (ver SecurityConfig). Las peticiones que cambian datos llevan el token CSRF.
 */
@RestController
@RequestMapping("/api/panel")
public class PanelController {

    private final AuthenticationManager authManager;
    private final SecurityContextRepository contexto;
    private final PanelService panel;
    private final ConfiguracionService configuracion;
    /** Renueva el token CSRF al iniciar sesión (el de antes del login deja de valer). */
    private final CsrfAuthenticationStrategy renovarCsrf;

    public PanelController(AuthenticationManager authManager, SecurityContextRepository contexto,
                           CsrfTokenRepository csrfTokens, PanelService panel, ConfiguracionService configuracion) {
        this.authManager = authManager;
        this.contexto = contexto;
        this.panel = panel;
        this.configuracion = configuracion;
        this.renovarCsrf = new CsrfAuthenticationStrategy(csrfTokens);
        this.renovarCsrf.setRequestHandler(new CsrfTokenRequestAttributeHandler());
    }

    // ---------- Sesión ----------

    /** Estado de la sesión. También entrega el token CSRF (cookie XSRF-TOKEN) al navegador. */
    @GetMapping("/sesion")
    public SesionResponse sesion(Authentication auth, CsrfToken csrf) {
        csrf.getToken();   // fuerza a generar la cookie XSRF-TOKEN
        boolean dentro = auth != null && auth.isAuthenticated()
                && auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_PERSONAL"));
        return new SesionResponse(dentro, dentro ? auth.getName() : null, dentro ? rol(auth) : null);
    }

    /** Inicia sesión. Credenciales incorrectas → 401 (sin decir si falla el usuario o la contraseña). */
    @PostMapping("/login")
    public SesionResponse login(@Valid @RequestBody LoginRequest req,
                                HttpServletRequest request, HttpServletResponse response) {
        Authentication auth = authManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(req.usuario().trim(), req.password()));
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth);
        SecurityContextHolder.setContext(ctx);
        request.getSession(true);
        request.changeSessionId();                    // evita la fijación de sesión
        contexto.saveContext(ctx, request, response);
        renovarCsrf.onAuthentication(auth, request, response);
        return new SesionResponse(true, auth.getName(), rol(auth));
    }

    private static boolean esAdmin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_" + PersonalService.ROL_ADMIN));
    }

    private static String rol(Authentication auth) {
        return esAdmin(auth) ? Personal.ADMIN : Personal.SEMIADMIN;
    }

    // ---------- Pedidos ----------

    @GetMapping("/pedidos/hoy")
    public ResponseEntity<List<PedidoPanel>> pedidosDeHoy() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(panel.pedidosDeHoy());
    }

    /**
     * Marca el pedido como entregado. Los pedidos pendientes de pago (registrados en el panel) se
     * cobran a la vez: cuerpo {"metodoPago": "EFECTIVO"} o {"metodoPago": "TARJETA_LOCAL"}.
     */
    @PostMapping("/pedidos/{numero}/entregar")
    public PedidoPanel entregar(@PathVariable String numero, @RequestBody(required = false) EntregarRequest req) {
        return panel.marcarEntregado(numero, req == null ? null : req.metodoPago());
    }

    /** Registra un pedido hecho por teléfono o en el mostrador (se paga al recogerlo). */
    @PostMapping("/pedidos")
    public ResponseEntity<PedidoPanel> registrar(@Valid @RequestBody RegistrarPedidoRequest req) {
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED).body(panel.registrarPedido(req));
    }

    // ---------- Productos ----------

    @GetMapping("/productos")
    public List<ProductoPanel> productos() {
        return panel.productos();
    }

    @PutMapping("/productos/{id}/disponible")
    public ProductoPanel cambiarDisponible(@PathVariable Integer id, @Valid @RequestBody DisponibleRequest req) {
        return panel.cambiarDisponible(id, req.disponible());
    }

    /** Activa o agota toda una sección de la carta. Devuelve la lista de productos actualizada. */
    @PutMapping("/categorias/{id}/disponible")
    public List<ProductoPanel> cambiarDisponibleCategoria(@PathVariable Integer id, @Valid @RequestBody DisponibleRequest req) {
        return panel.cambiarDisponibleCategoria(id, req.disponible());
    }

    /** Sección con franja (mañana, tarde o noche) abierta a mano: vuelve a seguir su horario normal. */
    @PutMapping("/categorias/{id}/horario")
    public List<ProductoPanel> volverAlHorario(@PathVariable Integer id) {
        return panel.volverAlHorario(id);
    }

    // ---------- Ingredientes ----------

    @GetMapping("/ingredientes")
    public List<IngredientePanel> ingredientes() {
        return panel.ingredientes();
    }

    /** Agotar un componente (ingrediente) bloquea todos los productos que lo llevan. */
    @PutMapping("/ingredientes/{id}/disponible")
    public List<IngredientePanel> cambiarDisponibleIngrediente(@PathVariable Integer id,
                                                               @Valid @RequestBody DisponibleRequest req) {
        return panel.cambiarDisponibleIngrediente(id, req.disponible());
    }

    // ---------- Servicio online ----------

    @GetMapping("/configuracion")
    public Configuracion configuracion() {
        return Configuracion.de(configuracion.obtener());
    }

    @PutMapping("/configuracion")
    public Configuracion actualizar(@Valid @RequestBody ActualizarConfiguracion req, Authentication auth) {
        // El semi-administrador puede cambiar el tiempo de espera, pero no encender ni apagar el servicio
        if (req.pedidosOnlineActivos() != null && !esAdmin(auth)) {
            throw new AccessDeniedException("Solo el administrador puede encender o apagar los pedidos online.");
        }
        return Configuracion.de(configuracion.actualizar(req.pedidosOnlineActivos(), req.tiempoEsperaMin()));
    }
}
