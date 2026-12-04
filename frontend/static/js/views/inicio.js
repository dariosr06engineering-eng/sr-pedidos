/**
 * views/inicio.js — Portada: estado del servicio de pedidos online.
 * (Las animaciones de aparición de la portada están en efectos.js.)
 */
window.App = window.App || {};
App.views = App.views || {};

App.views.inicio = (function () {
  const { qs } = App.utils;

  function init() {
    // Línea de estado bajo los botones de la portada: servicio activo y tiempo de espera
    const estado = qs("[data-choice-pedido]");
    const pintar = () => {
      const store = App.store;
      const carta = store.estadoCarta();
      if (carta === "cargando") {
        estado.dataset.estado = "cargando";
        estado.textContent = "Conectando con el servidor…";
      } else if (carta !== "ok") {
        estado.dataset.estado = "off";
        estado.textContent = "No se ha podido conectar con el servidor";
      } else if (store.pedidosOnlineActivos()) {
        estado.dataset.estado = "on";
        estado.textContent = `Pedidos online activos · Listo en unos ${store.tiempoEsperaMin()} min`;
      } else {
        estado.dataset.estado = "off";
        estado.textContent = "Ahora mismo no se aceptan pedidos online";
      }
    };
    App.store.subscribe(pintar);
    pintar();
  }

  return { init };
})();
