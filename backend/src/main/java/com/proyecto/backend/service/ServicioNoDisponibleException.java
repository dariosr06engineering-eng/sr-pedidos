package com.proyecto.backend.service;

/** El local ha desactivado los pedidos online desde el panel (503). */
public class ServicioNoDisponibleException extends RuntimeException {
    public ServicioNoDisponibleException(String mensaje) {
        super(mensaje);
    }
}
