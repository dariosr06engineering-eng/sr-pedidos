package com.proyecto.backend.web;

import com.proyecto.backend.dto.CrearPedidoRequest;
import com.proyecto.backend.model.ProductoNoIncluido;
import com.proyecto.backend.pago.PasarelaPago;
import com.proyecto.backend.pago.SesionPagoNoEncontradaException;
import com.proyecto.backend.service.NoEncontradoException;
import com.proyecto.backend.service.PedidoService;
import com.proyecto.backend.service.PedidoService.CobroIniciado;
import com.proyecto.backend.service.PedidoService.NoCompletado;
import com.proyecto.backend.service.PedidoService.Pagado;
import com.proyecto.backend.service.PedidoService.ResultadoPago;
import com.proyecto.backend.service.PedidoService.YaNoDisponible;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Pago de los pedidos con la pasarela.
 *
 *  POST /api/pagos                     crea el cobro y devuelve la página de pago (no guarda nada)
 *  GET  /api/pagos/{sesion}            al volver de la pasarela: 200 justificante · 202 aún pendiente ·
 *                                      410 no se ha cobrado nada (o, con motivo PEDIDO_ANTIGUO, ese pago
 *                                      ya fue un pedido que el informe semanal ha vaciado)
 *  POST /api/pagos/{pasarela}/aviso    aviso firmado de la pasarela (webhook) cuando el cliente paga
 */
@RestController
@RequestMapping("/api/pagos")
public class PagoController {

    private static final Logger log = LoggerFactory.getLogger(PagoController.class);
    /** Identificadores de cobro de las pasarelas: letras, números y guion bajo (cs_test_a1B2…). */
    private static final Pattern SESION = Pattern.compile("^[A-Za-z0-9_]{1,255}$");

    private final PedidoService pedidos;
    private final PasarelaPago pasarela;
    private final String urlPublica;

    public PagoController(PedidoService pedidos, PasarelaPago pasarela,
                          @Value("${app.pago.url-publica:}") String urlPublica) {
        this.pedidos = pedidos;
        this.pasarela = pasarela;
        String u = urlPublica == null ? "" : urlPublica.trim();
        this.urlPublica = u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
        // Con pagos reales la vuelta tras pagar no puede depender de la cabecera Host que manda el
        // navegador: hace falta la dirección pública fija (y con https).
        if (pasarela.modoReal()) {
            if (this.urlPublica.isEmpty()) {
                throw new IllegalStateException("Con pagos reales hay que definir URL_PUBLICA (p. ej. https://midominio.es).");
            }
            if (!this.urlPublica.startsWith("https://")) {
                throw new IllegalStateException("Con pagos reales URL_PUBLICA debe empezar por https:// (ahora: " + this.urlPublica + ").");
            }
        } else if (this.urlPublica.isEmpty()) {
            log.info("URL_PUBLICA no definida: tras pagar se vuelve a la dirección con la que se abrió la web (bien en pruebas, "
                    + "obligatoria con pagos reales).");
        }
    }

    /** Respuesta al iniciar el pago: a dónde enviar al cliente. */
    public record PagoIniciado(String sesionId, String urlPago, BigDecimal total,
                               List<ProductoNoIncluido> productosNoIncluidos) {
        static PagoIniciado de(CobroIniciado c) {
            return new PagoIniciado(c.sesionId(), c.urlPago(), c.total(), c.productosNoIncluidos());
        }
    }

    /**
     * Crea el cobro en la pasarela. La cabecera Idempotency-Key (UUID por intento de pago) es
     * obligatoria: repetir la petición con la misma clave y la misma cesta devuelve el mismo cobro.
     */
    @PostMapping
    public ResponseEntity<PagoIniciado> iniciar(@RequestHeader("Idempotency-Key") UUID clave,
                                                @Valid @RequestBody CrearPedidoRequest request) {
        CobroIniciado cobro = pedidos.iniciarCobro(request, clave, urlBase());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(PagoIniciado.de(cobro));
    }

    /** Estado del pago al volver de la pasarela; si está pagado, registra el pedido y devuelve el justificante. */
    @GetMapping("/{sesion}")
    public ResponseEntity<?> consultar(@PathVariable String sesion) {
        if (!SESION.matcher(sesion).matches()) throw new NoEncontradoException("No existe ese pago.");
        ResultadoPago r = pedidos.confirmar(sesion);
        if (r instanceof Pagado p) {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(p.pedido());
        }
        if (r instanceof YaNoDisponible y) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.GONE, y.mensaje());
            pd.setProperty("motivo", "PEDIDO_ANTIGUO");
            pd.setProperty("numeroPedido", y.numeroPedido());
            return ResponseEntity.status(HttpStatus.GONE).cacheControl(CacheControl.noStore()).body(pd);
        }
        if (r instanceof NoCompletado n) {
            return ResponseEntity.status(HttpStatus.GONE).cacheControl(CacheControl.noStore())
                    .body(ProblemDetail.forStatusAndDetail(HttpStatus.GONE, n.mensaje()));
        }
        return ResponseEntity.status(HttpStatus.ACCEPTED).cacheControl(CacheControl.noStore())
                .body(Map.of("estado", "PENDIENTE"));
    }

    /**
     * Aviso de la pasarela (webhook). Se comprueba su firma; si es un pago completado, se registra el
     * pedido. Responde 200 si lo ha procesado (o no le interesa), 400 si la firma no es válida y 5xx
     * si algo falla (la pasarela lo reintentará más tarde).
     */
    @PostMapping("/{nombre}/aviso")
    public ResponseEntity<Void> aviso(@PathVariable String nombre, @RequestBody(required = false) byte[] cuerpo,
                                      HttpServletRequest request) {
        if (!pasarela.nombre().equals(nombre)) throw new NoEncontradoException("No existe esa pasarela.");
        String texto = cuerpo == null ? "" : new String(cuerpo, StandardCharsets.UTF_8);
        pasarela.sesionDelAviso(texto, request::getHeader).ifPresent(sesion -> {
            try {
                pedidos.confirmar(sesion);
            } catch (SesionPagoNoEncontradaException e) {
                log.warn("Aviso de un cobro que la pasarela no encuentra: {}", sesion);
            }
        });
        return ResponseEntity.ok().build();
    }

    /** Dirección de la web para volver tras pagar: URL_PUBLICA o, si no está definida, la de esta petición. */
    private String urlBase() {
        if (!urlPublica.isEmpty()) return urlPublica;
        return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
    }
}
