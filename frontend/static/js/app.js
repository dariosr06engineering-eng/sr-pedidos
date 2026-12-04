/**
 * app.js — Arranque: inicializa vistas, acciones globales y router.
 */
(function () {
  const { qs } = App.utils;
  const { router, store, views } = App;

  const cart = qs("[data-cart]");
  const backdrop = qs(".cart-backdrop");
  const toggleBtn = qs(".cart-toggle");
  const esMovil = window.matchMedia("(max-width: 999px)");

  // Lo que queda detrás de la cesta cuando se abre en el móvil (no se puede tocar ni enfocar)
  const fondo = [qs(".site-header"), qs(".catalogo"), qs(".site-footer"), qs("[data-cart-bar]")];

  function setCartOpen(abierta) {
    const modal = abierta && esMovil.matches;
    cart.classList.toggle("is-open", abierta);
    backdrop.hidden = !abierta;
    toggleBtn.setAttribute("aria-expanded", String(abierta));
    document.body.style.overflow = modal ? "hidden" : "";
    // En el móvil la cesta es un panel encima de la página: se comporta como un diálogo
    if (modal) { cart.setAttribute("role", "dialog"); cart.setAttribute("aria-modal", "true"); }
    else { cart.removeAttribute("role"); cart.removeAttribute("aria-modal"); }
    fondo.forEach((n) => { if (n) n.inert = modal; });
    if (abierta) qs(".cart__close", cart).focus();
  }

  const acciones = {
    "toggle-cart": () => {
      if (router.current() !== "pedido") return router.go("pedido");
      setCartOpen(!cart.classList.contains("is-open"));
    },
    "go-checkout": () => { setCartOpen(false); router.go("checkout"); },
    "go-pedido": () => router.go("pedido"),
    "print": () => window.print(),
    "new-order": () => { store.resetPedido(); router.go("pedido"); },
    "comprobar-pago": () => views.pago.reintentar(),
    "copiar-enlace": () => views.justificante.copiarEnlace(),
    "volver-cesta": () => router.go(store.puedePagar() ? "checkout" : "pedido")
  };

  document.addEventListener("click", (e) => {
    const btn = e.target.closest("[data-action]");
    if (btn && acciones[btn.dataset.action]) acciones[btn.dataset.action]();
  });

  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && cart.classList.contains("is-open")) {
      setCartOpen(false);
      toggleBtn.focus();
    }
  });

  // Al cambiar de vista o pasar a escritorio, el panel móvil se cierra
  document.addEventListener("app:route", () => setCartOpen(false));
  esMovil.addEventListener("change", () => setCartOpen(false));

  /** Trae del backend la carta con la disponibilidad de este momento. */
  async function refrescarCarta() {
    try {
      store.aplicarCarta(await App.api.obtenerCarta());
    } catch (e) {
      store.marcarErrorCarta();
    }
  }
  App.app = { refrescarCarta };

  // Al volver de la pasarela de pago la dirección es /?pago=<id del cobro>#/pago: se guarda el id
  // y se limpia la dirección (así recargar o compartir la página no lo arrastra).
  const params = new URLSearchParams(location.search);
  const pagoVuelta = params.get("pago");
  if (pagoVuelta && /^[A-Za-z0-9_]{1,255}$/.test(pagoVuelta)) {
    store.guardarPagoEnCurso(pagoVuelta);
    history.replaceState(null, "", location.pathname + "#/pago");
  } else if (params.has("pago")) {
    history.replaceState(null, "", location.pathname + location.hash);
  }

  views.inicio.init();
  views.carta.init();
  views.catalogo.init();
  views.checkout.init();
  views.pago.init();
  views.justificante.init();

  // Se espera a la carta (máx. 4 s) antes de resolver la ruta, para que recargar en
  // "Pago" no devuelva al cliente a la cesta mientras la carta aún está llegando.
  Promise.race([refrescarCarta(), new Promise((r) => setTimeout(r, 4000))]).then(() => router.start());

  // Al volver a la pestaña o entrar en el pedido se actualiza la disponibilidad
  // (por ejemplo, a las 20:00 se abren las secciones de noche).
  document.addEventListener("visibilitychange", () => { if (!document.hidden) refrescarCarta(); });
  document.addEventListener("app:route", (e) => {
    if (["pedido", "checkout", "carta"].includes(e.detail.ruta)) refrescarCarta();
  });
})();
