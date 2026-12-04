package com.proyecto.backend.web;

import com.proyecto.backend.dto.PedidoResponse;
import com.proyecto.backend.service.NoEncontradoException;
import com.proyecto.backend.service.PedidoService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.regex.Pattern;

/**
 * «Mi pedido»: el cliente vuelve a ver su pedido con el enlace que recibe al pagar
 * (/#/mi-pedido/<token>), por si cierra la página o pierde el justificante.
 *
 *  GET /api/pedidos/{token}   200 el pedido (con su estado actual) · 404 no existe o ya se vació
 *
 * Solo lee la base de datos (no llama a la pasarela de pago). El token son 64 caracteres
 * hexadecimales al azar: no se puede adivinar. Límite de consultas por IP en LimitePeticionesFilter.
 */
@RestController
@RequestMapping("/api/pedidos")
public class MiPedidoController {

    private static final Pattern TOKEN = Pattern.compile("^[0-9a-f]{64}$");
    static final String NO_DISPONIBLE = "No encontramos ese pedido. Los pedidos se guardan hasta el lunes "
            + "siguiente; si es más antiguo, ya no está disponible.";

    private final PedidoService pedidos;

    public MiPedidoController(PedidoService pedidos) {
        this.pedidos = pedidos;
    }

    @GetMapping("/{token}")
    public ResponseEntity<PedidoResponse> consultar(@PathVariable String token) {
        if (!TOKEN.matcher(token).matches()) throw new NoEncontradoException(NO_DISPONIBLE);
        PedidoResponse p = pedidos.porToken(token).orElseThrow(() -> new NoEncontradoException(NO_DISPONIBLE));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(p);
    }
}
