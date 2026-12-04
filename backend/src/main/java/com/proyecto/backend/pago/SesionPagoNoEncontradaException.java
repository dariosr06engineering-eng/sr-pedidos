package com.proyecto.backend.pago;

/** La pasarela no conoce ese cobro (404). */
public class SesionPagoNoEncontradaException extends RuntimeException {
    public SesionPagoNoEncontradaException() {
        super("No existe ese pago.");
    }
}
