/**
 * router.js — Enrutado por hash:
 *   #/inicio · #/carta · #/pedido → #/checkout → (pasarela de pago) → #/pago → #/mi-pedido/<token>
 * #/mi-pedido/<token> es el enlace del pedido que el cliente puede guardar (vista «justificante»).
 * Incluye guardas para que no se pueda saltar pasos del flujo de compra.
 */
window.App = window.App || {};

App.router = (function () {
  const { qs, qsa } = App.utils;
  const store = App.store;
  const RUTAS = ["inicio", "carta", "pedido", "checkout", "pago", "justificante", "aviso-legal", "privacidad", "cookies"];
  const FLUJO_PEDIDO = ["pedido", "checkout", "justificante"];
  /** Vistas que se muestran como un paso del flujo de pedido (la confirmación del pago es el paso «Pago»). */
  const PASO = { pago: "checkout", "mi-pedido": "justificante" };
  /** Rutas que usan la vista de otra (data-view). */
  const VISTA = { "mi-pedido": "justificante" };
  /** #/mi-pedido/<token>: 64 caracteres hexadecimales. */
  const MI_PEDIDO = /^mi-pedido\/([0-9a-f]{64})$/;
  const NOMBRE = "Pedidos SR";
  const TITULOS = {
    inicio: NOMBRE,
    carta: "Catálogo · " + NOMBRE,
    pedido: "Pedido online · " + NOMBRE,
    checkout: "Pago · " + NOMBRE,
    pago: "Confirmando el pago · " + NOMBRE,
    justificante: "Justificante · " + NOMBRE,
    "mi-pedido": "Tu pedido · " + NOMBRE,
    "aviso-legal": "Aviso legal · " + NOMBRE,
    privacidad: "Privacidad · " + NOMBRE,
    cookies: "Cookies · " + NOMBRE
  };

  /** Devuelve la ruta a la que hay que redirigir, o null si se puede entrar. */
  const guardas = {
    checkout: () => (store.puedePagar() ? null : "pedido"),
    pago: () => (store.getPagoEnCurso() ? null : (store.getUltimoPedido() ? "justificante" : "pedido")),
    justificante: () => {
      const p = store.getUltimoPedido();
      if (!p) return "pedido";
      return p.tokenConsulta ? "mi-pedido/" + p.tokenConsulta : null;
    }
  };

  let actual = null;
  /** Parámetro de la ruta actual (el token de #/mi-pedido/<token>), o null. */
  let parametro = null;

  function parse() {
    const ruta = location.hash.replace(/^#\/?/, "");
    parametro = null;
    const mi = MI_PEDIDO.exec(ruta);
    if (mi) { parametro = mi[1]; return "mi-pedido"; }
    if (ruta === "catalogo") return "pedido"; // compatibilidad con enlaces antiguos
    return RUTAS.includes(ruta) ? ruta : "inicio";
  }

  function go(ruta) {
    if (location.hash === "#/" + ruta) resolve();
    else location.hash = "/" + ruta;
  }

  function resolve() {
    let ruta = parse();
    // Las guardas pueden encadenarse (pago → justificante → mi-pedido/<token>)
    for (let i = 0; i < 3; i++) {
      const redireccion = guardas[ruta] && guardas[ruta]();
      if (!redireccion) break;
      history.replaceState(null, "", "#/" + redireccion);
      ruta = parse();
    }
    const destino = parametro ? ruta + "/" + parametro : ruta;
    if (location.hash !== "#/" + destino) history.replaceState(null, "", "#/" + destino);

    const vistaDom = VISTA[ruta] || ruta;
    qsa("[data-view]").forEach((v) => { v.hidden = v.dataset.view !== vistaDom; });
    document.body.dataset.route = vistaDom;
    const paso = PASO[ruta] || ruta;
    document.body.classList.toggle("is-order-flow", FLUJO_PEDIDO.includes(paso));
    actualizarStepper(paso);
    actualizarNav(ruta);
    document.title = TITULOS[ruta];

    const vista = App.views[ruta === "pedido" ? "catalogo" : vistaDom];
    if (vista && vista.onEnter) vista.onEnter(parametro);

    if (actual !== null && actual !== ruta) {
      window.scrollTo(0, 0);
      const titulo = qs(`[data-view="${vistaDom}"] h1`);
      if (titulo) titulo.focus({ preventScroll: true });
    }
    actual = ruta;
    document.dispatchEvent(new CustomEvent("app:route", { detail: { ruta } }));
  }

  function actualizarStepper(ruta) {
    const idx = FLUJO_PEDIDO.indexOf(ruta);
    qsa(".stepper__step").forEach((paso) => {
      const i = FLUJO_PEDIDO.indexOf(paso.dataset.step);
      paso.classList.toggle("is-active", i === idx);
      paso.classList.toggle("is-done", idx > -1 && i < idx);
      if (i === idx) paso.setAttribute("aria-current", "step");
      else paso.removeAttribute("aria-current");
    });
  }

  function actualizarNav(ruta) {
    qsa("[data-nav]").forEach((a) => {
      if (a.dataset.nav === ruta) a.setAttribute("aria-current", "page");
      else a.removeAttribute("aria-current");
    });
  }

  function start() {
    window.addEventListener("hashchange", resolve);
    resolve();
  }

  return { start, go, current: () => actual };
})();
