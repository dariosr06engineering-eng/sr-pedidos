package com.proyecto.backend.web;

import com.proyecto.backend.service.VentasService;
import com.proyecto.backend.service.VentasService.Detalle;
import com.proyecto.backend.service.VentasService.Serie;
import com.proyecto.backend.service.VentasService.Vista;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Estadísticas de ventas del panel (requiere sesión del panel, como todo /api/panel/**).
 *
 *  GET /api/panel/ventas?vista=DIARIA|SEMANAL|MENSUAL|ANUAL&atras=0   gráfico (barras y cifras)
 *  GET /api/panel/ventas/detalle?desde=2026-11-03&hasta=2026-11-09     detalle de un periodo
 */
@RestController
@RequestMapping("/api/panel/ventas")
public class VentasController {

    private final VentasService ventas;

    public VentasController(VentasService ventas) {
        this.ventas = ventas;
    }

    @GetMapping
    public ResponseEntity<Serie> serie(@RequestParam(defaultValue = "DIARIA") Vista vista,
                                       @RequestParam(defaultValue = "0") int atras) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ventas.serie(vista, atras));
    }

    @GetMapping("/detalle")
    public ResponseEntity<Detalle> detalle(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ventas.detalle(desde, hasta, VentasService.textoPeriodo(desde, hasta)));
    }
}
