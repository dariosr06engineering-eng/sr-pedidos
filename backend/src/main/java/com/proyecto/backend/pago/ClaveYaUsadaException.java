package com.proyecto.backend.pago;

/** La misma Idempotency-Key se ha usado antes con otro pedido distinto (409). */
public class ClaveYaUsadaException extends RuntimeException {
    public ClaveYaUsadaException() {
        super("Esta petición de pago ya se usó con otro pedido. Recarga la página e inténtalo de nuevo.");
    }
}
