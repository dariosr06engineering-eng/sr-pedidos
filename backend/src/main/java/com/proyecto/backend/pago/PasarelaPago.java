package com.proyecto.backend.pago;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Pasarela de pago (el "enchufe"). Todo lo propio de una pasarela concreta (Stripe, Redsys…)
 * vive en una implementación de esta interfaz; el resto de la aplicación solo conoce estos
 * métodos. Para cambiar de pasarela basta con escribir otra implementación.
 *
 * Flujo (cobro en dos pasos):
 *   1. {@link #crearSesion}: el cliente va a la página de pago de la pasarela. En nuestra base de
 *      datos no se guarda nada: el contenido del pedido viaja en los metadatos del cobro.
 *   2. El cliente paga. Con tarjeta el importe queda solo AUTORIZADO (retenido, sin cobrar).
 *   3. {@link #consultar} (al volver el cliente o al llegar el aviso firmado de la pasarela):
 *      el servidor vuelve a comprobar el pedido y {@link #cobrar} cobra solo lo que se puede
 *      servir, o {@link #cancelar} libera la retención si no queda nada.
 *   Los métodos que no admiten cobro en dos pasos (p. ej. Bizum) llegan ya COBRADOS.
 */
public interface PasarelaPago {

    /** Nombre corto de la pasarela, usado en la ruta de sus avisos: /api/pagos/{nombre}/aviso. */
    String nombre();

    /** ¿Está configurada (claves presentes)? Si no, la web no acepta pedidos. */
    boolean configurada();

    /** ¿Mueve dinero de verdad (claves de producción)? Entonces URL_PUBLICA es obligatoria. */
    default boolean modoReal() {
        return false;
    }

    /**
     * Crea el cobro y devuelve la dirección de la página de pago.
     * Con la misma {@code claveIdempotencia} y los mismos datos devuelve el mismo cobro (reintentos);
     * con la misma clave y datos distintos lanza {@link ClaveYaUsadaException}.
     */
    SesionPago crearSesion(NuevoCobro cobro, String claveIdempotencia);

    /** Estado actual del cobro, consultado a la pasarela. */
    EstadoCobro consultar(String sesionId);

    /**
     * Comprueba la firma de un aviso de la pasarela y devuelve el cobro al que se refiere si es un
     * aviso de pago completado (vacío si es un aviso que no nos interesa).
     *
     * @param cabecera para leer las cabeceras de la petición (cada pasarela firma a su manera)
     * @throws AvisoNoValidoException si la firma no es válida
     */
    Optional<String> sesionDelAviso(String cuerpo, Function<String, String> cabecera);

    /**
     * Cobra un pago AUTORIZADO por las líneas indicadas (pueden ser menos que las autorizadas: el
     * resto se libera sin cobrarse). El importe cobrado es la suma de las líneas. {@code incluidos}
     * son los productos cobrados, para poder rehacer el pedido si la respuesta de la pasarela se pierde.
     */
    void cobrar(String referenciaPago, List<LineaCobro> lineas, String numeroPedido, String incluidos);

    /** Importe total de unas líneas, en céntimos. */
    static long total(List<LineaCobro> lineas) {
        return lineas.stream().mapToLong(l -> l.precioUnitarioCentimos() * l.cantidad()).sum();
    }

    /** Libera la retención de un pago AUTORIZADO sin cobrar nada. */
    void cancelar(String referenciaPago);

    /** Apunta el número de pedido en el pago (para verlo en el panel de la pasarela). No es crítico. */
    void anotarPedido(String referenciaPago, String numeroPedido);

    /**
     * Cierra un cobro que sigue sin pagar (se acabó el tiempo para pagar): a partir de ahí la
     * pasarela no deja pagarlo. Si ya está pagado o cerrado, no hace nada.
     */
    void caducar(String sesionId);

    // ---------- Datos que se intercambian con la pasarela ----------

    /** Una línea tal y como se muestra en la página de pago. */
    record LineaCobro(String nombre, long precioUnitarioCentimos, int cantidad) { }

    /**
     * Cobro a crear. {@code metadatos} se guardan en la pasarela y vuelven intactos en
     * {@link EstadoCobro#metadatos()} (máx. 50 claves de hasta 40 caracteres y valores de hasta 500).
     * {@code caducaEn}: hasta cuándo deja pagar la propia pasarela, como respaldo del cierre programado.
     */
    record NuevoCobro(List<LineaCobro> lineas, String email, String descripcion, Map<String, String> metadatos,
                      String urlExito, String urlCancelacion, Instant caducaEn) { }

    /** Cobro creado: su identificador y la página de pago a la que se envía al cliente. */
    record SesionPago(String id, String url) { }

    enum Estado {
        /** El cliente aún no ha pagado (o el pago se está procesando). */
        PENDIENTE,
        /** Importe retenido en la tarjeta, sin cobrar todavía: falta {@link #cobrar} o {@link #cancelar}. */
        AUTORIZADO,
        /** Ya cobrado (métodos sin cobro en dos pasos, o cobrado en un intento anterior). */
        COBRADO,
        /** Caducado, cancelado o fallido: no se ha cobrado nada. */
        NO_COMPLETADO
    }

    /**
     * Estado de un cobro.
     *
     * @param referenciaPago  identificador del pago en la pasarela (null si aún no hay pago)
     * @param importeCentimos importe autorizado o cobrado
     * @param metodo          TARJETA, APPLE_PAY, GOOGLE_PAY, BIZUM…
     * @param incluidos       si ya se cobró antes, los productos que se cobraron (null si no consta)
     * @param pagadoEn        cuándo pagó (autorizó) el cliente, en segundos desde 1970 (0 si no se sabe)
     */
    record EstadoCobro(String sesionId, Estado estado, String referenciaPago, long importeCentimos,
                       String metodo, Map<String, String> metadatos, String incluidos, long pagadoEn) { }
}
