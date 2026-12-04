package com.proyecto.backend.web;

import com.proyecto.backend.dto.CartaResponse;
import com.proyecto.backend.service.CartaService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/carta")
public class CartaController {

    private final CartaService cartaService;

    public CartaController(CartaService cartaService) {
        this.cartaService = cartaService;
    }

    /** Carta completa con precios y disponibilidad de este momento (no se cachea). */
    @GetMapping
    public ResponseEntity<CartaResponse> carta() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cartaService.cartaActual());
    }
}
