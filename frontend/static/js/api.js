/**
 * api.js — Llamadas de la web del cliente al backend (usa la base común de api-base.js).
 */
window.App = window.App || {};

App.api = (function () {
  const { peticion, ApiError } = App.http;

  /** Carta completa con precios y disponibilidad de este momento. */
  function obtenerCarta() {
    return peticion("/carta", { cache: "no-store" });
  }

  /**
   * Empieza el pago: el servidor crea el cobro en la pasarela y devuelve la página de pago
   * ({ sesionId, urlPago, total, productosNoIncluidos }). Todavía no se guarda ningún pedido.
   * Nunca se envían datos de tarjeta ni precios. `claveIdempotencia` identifica este intento:
   * repetir la petición (doble clic, reintento) devuelve el mismo cobro.
   */
  function iniciarPago({ nombre, email, telefono, lineas }, claveIdempotencia) {
    return peticion("/pagos", {
      method: "POST",
      headers: { "Idempotency-Key": claveIdempotencia },
      body: { nombre, email, telefono, lineas },
      sinConexion: "No se ha podido conectar con el servidor. Comprueba tu conexión y pulsa otra vez: "
        + "no se ha realizado ningún cargo."
    });
  }

  /**
   * Estado del pago al volver de la pasarela. Devuelve el justificante (con `numeroPedido`) si ya
   * está pagado, o `{ estado: "PENDIENTE" }` si aún se está confirmando. Si no se ha cobrado nada,
   * lanza un ApiError con status 410.
   */
  function consultarPago(sesionId) {
    return peticion("/pagos/" + encodeURIComponent(sesionId), { cache: "no-store" });
  }

  /** Pedido del enlace «Mi pedido» (/#/mi-pedido/<token>). 404 si no existe o ya se vació. */
  function consultarPedido(token) {
    return peticion("/pedidos/" + encodeURIComponent(token), { cache: "no-store" });
  }

  return { obtenerCarta, iniciarPago, consultarPago, consultarPedido, ApiError };
})();
