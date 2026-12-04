package com.proyecto.backend.pago;

/** Aviso de la pasarela con firma ausente o no válida (400): se ignora. */
public class AvisoNoValidoException extends RuntimeException {
    public AvisoNoValidoException(String mensaje) {
        super(mensaje);
    }
}
