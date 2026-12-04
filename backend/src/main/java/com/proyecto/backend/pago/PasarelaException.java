package com.proyecto.backend.pago;

/** La pasarela de pago no ha respondido o ha dado un error (502). El mensaje es para el cliente. */
public class PasarelaException extends RuntimeException {
    public PasarelaException(String mensaje) {
        super(mensaje);
    }

    public PasarelaException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
