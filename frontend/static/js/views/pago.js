/**
 * views/pago.js — Al volver de la pasarela de pago: espera a que el pedido quede confirmado.
 *
 * La pasarela devuelve al cliente a /?pago=<id del cobro>#/pago (app.js guarda el id y limpia la
 * dirección). Aquí se pregunta al backend (GET /api/pagos/{id}) hasta tener respuesta:
 *   200 → pedido registrado: se guarda el justificante y se muestra en su enlace (#/mi-pedido/<token>).
 *   202 → el pago aún se está confirmando: se vuelve a preguntar en un momento.
 *   410 → no se ha cobrado nada (pago abandonado, o se agotó todo / el local cerró mientras se
 *         pagaba): se explica y la cesta sigue intacta para volver a intentarlo.
 */
window.App = window.App || {};
App.views = App.views || {};

App.views.pago = (function () {
  const { qs } = App.utils;
  const store = App.store;
  const ESPERA_MS = 1500;
  const MAX_INTENTOS = 40;          // ~1 minuto preguntando antes de pedir al cliente que compruebe

  let el = {};
  let temporizador = null;
  let consultando = false;

  function init() {
    el = {
      icono: qs("[data-pago-icono]"),
      titulo: qs("[data-pago-titulo]"),
      mensaje: qs("[data-pago-mensaje]"),
      acciones: qs("[data-pago-acciones]"),
      reintentar: qs("[data-pago-reintentar]")
    };
  }

  function mostrar({ estado, titulo, mensaje, reintentar = false }) {
    el.icono.dataset.estado = estado;
    el.icono.textContent = estado === "error" ? "!" : "";
    el.titulo.textContent = titulo;
    el.mensaje.textContent = mensaje;
    el.acciones.hidden = estado === "cargando";
    el.reintentar.hidden = !reintentar;
  }

  function esperando() {
    mostrar({
      estado: "cargando",
      titulo: "Confirmando tu pago…",
      mensaje: "Estamos confirmando tu pedido con el local. No cierres esta página."
    });
  }

  async function comprobar(intento = 1) {
    clearTimeout(temporizador);
    const sesion = store.getPagoEnCurso();
    if (!sesion) { App.router.go(store.getUltimoPedido() ? "justificante" : "pedido"); return; }
    if (consultando) return;
    consultando = true;
    try {
      const resp = await App.api.consultarPago(sesion);
      if (resp && resp.numeroPedido) {
        store.guardarPedidoConfirmado(resp);
        App.router.go(resp.tokenConsulta ? "mi-pedido/" + resp.tokenConsulta : "justificante");
        return;
      }
      // 202: aún pendiente
      if (intento >= MAX_INTENTOS) {
        mostrar({
          estado: "error",
          titulo: "Aún no hemos recibido la confirmación del pago",
          mensaje: "Si acabas de pagar, espera unos segundos y pulsa «Comprobar otra vez». "
            + "Si no llegaste a completar el pago, no se te ha cobrado nada.",
          reintentar: true
        });
        return;
      }
      temporizador = setTimeout(() => comprobar(intento + 1), ESPERA_MS);
    } catch (err) {
      if (err.status === 410 && err.datos && err.datos.motivo === "PEDIDO_ANTIGUO") {
        // Este pago ya fue un pedido (de una semana anterior) y ya no está guardado
        store.olvidarPagoEnCurso();
        mostrar({ estado: "error", titulo: "Este pedido ya no está disponible", mensaje: err.message });
        return;
      }
      if (err.status === 410 || err.status === 404) {
        store.olvidarPagoEnCurso();
        App.app.refrescarCarta();
        mostrar({
          estado: "error",
          titulo: "No se ha completado el pedido",
          mensaje: err.message || "No se ha realizado ningún cargo. Puedes volver a intentarlo."
        });
        return;
      }
      // Sin conexión o error momentáneo del servidor o de la pasarela: se vuelve a intentar
      if (intento >= MAX_INTENTOS) {
        mostrar({
          estado: "error",
          titulo: "No hemos podido confirmar el pago",
          mensaje: (err.message || "Ha habido un problema de conexión.")
            + " Pulsa «Comprobar otra vez» en unos segundos. No se te cobrará dos veces.",
          reintentar: true
        });
        return;
      }
      temporizador = setTimeout(() => comprobar(intento + 1), ESPERA_MS * 2);
    } finally {
      consultando = false;
    }
  }

  function onEnter() {
    esperando();
    comprobar();
  }

  function reintentar() {
    esperando();
    comprobar();
  }

  /** Al salir de esta vista se deja de preguntar. */
  document.addEventListener("app:route", (e) => {
    if (e.detail.ruta !== "pago") clearTimeout(temporizador);
  });

  return { init, onEnter, reintentar };
})();
