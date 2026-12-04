package com.proyecto.backend.model;

/**
 * Producto que el cliente pidió pero no entró en el pedido.
 * Se guarda como JSON en pedidos.productos_no_incluidos.
 */
public record ProductoNoIncluido(Integer productoId, String nombre, Motivo motivo) {

    public enum Motivo {
        /** No existe, está marcado como no disponible o su sección está desactivada. */
        AGOTADO,
        /** Solo se vende en la franja de noche y se pidió fuera de ella. */
        SOLO_NOCHE,
        /** Solo se vende en la franja de mañana o de tarde y se pidió fuera de ella. */
        FUERA_DE_HORARIO,
        /** Lleva un componente (ingrediente) que se ha agotado. */
        FALTA_INGREDIENTE
    }
}
