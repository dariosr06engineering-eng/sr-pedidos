package com.proyecto.backend.model.enums;

/** Cómo llegó el pedido. */
public enum OrigenPedido {
    /** Desde la web, pagado con la pasarela. */
    ONLINE,
    /** Registrado por el personal en el panel: encargo por teléfono (se paga al recoger). */
    TELEFONO,
    /** Registrado por el personal en el panel: pedido hecho en el mostrador (se paga al recoger). */
    LOCAL
}
