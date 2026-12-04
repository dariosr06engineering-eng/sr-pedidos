package com.proyecto.backend.service;

/** El pedido no se puede registrar (producto inexistente, no disponible...). */
public class PedidoInvalidoException extends RuntimeException {
    public PedidoInvalidoException(String mensaje) {
        super(mensaje);
    }
}
