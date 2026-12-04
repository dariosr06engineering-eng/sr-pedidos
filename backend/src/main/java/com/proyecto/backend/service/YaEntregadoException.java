package com.proyecto.backend.service;

/** El pedido ya se había entregado (409): evita entregarlo dos veces. */
public class YaEntregadoException extends RuntimeException {
    public YaEntregadoException(String mensaje) {
        super(mensaje);
    }
}
