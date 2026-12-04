/**
 * views/checkout.js — Datos de recogida, resumen y paso a la pasarela de pago.
 *
 * Flujo del pago:
 *   1. Se valida el formulario.
 *   2. El backend crea el cobro en la pasarela (POST /api/pagos) con los importes calculados
 *      con los precios de la base de datos. Todavía no se guarda ningún pedido.
 *   3. El cliente va a la página de pago de la pasarela (Stripe) y paga allí: los datos de la
 *      tarjeta nunca pasan por esta web.
 *   4. Al terminar vuelve a #/pago (views/pago.js), que espera a que el pedido quede confirmado.
 * Al backend solo viajan contacto y líneas: ni datos de tarjeta ni precios.
 */
window.App = window.App || {};
App.views = App.views || {};

App.views.checkout = (function () {
  const { qs, qsa, formatEUR, escapeHtml } = App.utils;
  const store = App.store;

  let el = {};
  let procesando = false;

  function init() {
    el = {
      form: qs("[data-checkout-form]"),
      list: qs("[data-summary-list]"),
      total: qs("[data-summary-total]"),
      payBtn: qs("[data-pay-button]"),
      payLabel: qs("[data-pay-label]"),
      error: qs("[data-form-error]"),
      agotadosNote: qs("[data-summary-agotados]"),
      tiempoPago: qs("[data-tiempo-pago]")
    };

    el.form.addEventListener("input", (e) => {
      const input = e.target;
      if (input.classList.contains("is-invalid") && input.checkValidity()) {
        input.classList.remove("is-invalid");
        input.removeAttribute("aria-invalid");
        const nota = qs(`[data-error-campo="${input.name}"]`, el.form);
        if (nota) nota.hidden = true;
      }
    });

    el.form.addEventListener("submit", onSubmit);
    store.subscribe(render);
  }

  function render() {
    const items = store.items();
    el.list.innerHTML = items.map(({ producto, cantidad, noDisponible, motivo, faltan, subtotalCents }) => `
      <li class="summary-item ${noDisponible ? "is-agotado" : ""}">
        <span><span class="summary-item__qty">${escapeHtml(cantidad)}×</span>${escapeHtml(producto.nombre)}
          ${noDisponible ? `<span class="badge-agotado">${escapeHtml(store.etiquetaNoDisponible(motivo, faltan))}</span>` : ""}</span>
        <span class="summary-item__price">${noDisponible ? "—" : formatEUR(subtotalCents)}</span>
      </li>`).join("");

    const hayAgotados = items.some((it) => it.noDisponible);
    el.agotadosNote.hidden = !hayAgotados;

    const total = formatEUR(store.totalCents());
    el.total.textContent = total;

    const carta = store.getCarta();
    const minutos = carta && carta.tiempoPagoMin;
    el.tiempoPago.hidden = !minutos;
    el.tiempoPago.textContent = minutos
      ? `Tendrás ${minutos} minutos para completar el pago. Pasado ese tiempo el pago se cancela sin cobrarte nada y puedes volver a intentarlo.`
      : "";
    if (!procesando) {
      el.payLabel.textContent = "Ir a pagar " + total;
      el.payBtn.disabled = !store.puedePagar();
      if (!store.pedidosOnlineActivos()) {
        mostrarError("Ahora mismo el local no está aceptando pedidos online. Inténtalo más tarde.", false);
      }
    }
  }

  function validar() {
    let primero = null;
    qsa("input", el.form).forEach((input) => {
      const ok = input.checkValidity();
      input.classList.toggle("is-invalid", !ok);
      if (ok) input.removeAttribute("aria-invalid");
      else { input.setAttribute("aria-invalid", "true"); primero = primero || input; }
    });
    if (primero) {
      mostrarError("Revisa los campos marcados.", false);
      primero.focus();
    } else {
      el.error.hidden = true;
    }
    return !primero;
  }

  function onSubmit(e) {
    e.preventDefault();
    if (procesando) return;              // evita dobles envíos
    if (!validar()) return;
    if (!store.hayDisponibles()) {
      mostrarError("No queda ningún producto disponible en tu cesta.");
      return;
    }
    const datos = new FormData(el.form);
    irAPagar({
      nombre: datos.get("nombre").trim(),
      email: datos.get("email").trim(),
      telefono: datos.get("telefono").trim()
    });
  }

  async function irAPagar(cliente, reintento = false) {
    setCargando(true);
    el.error.hidden = true;
    try {
      const cobro = await App.api.iniciarPago({ ...cliente, lineas: store.lineasParaApi() },
        store.getClaveIdempotencia());
      store.guardarPagoEnCurso(cobro.sesionId);
      // A la página de pago de la pasarela. Al volver, la web continúa en #/pago.
      window.location.assign(cobro.urlPago);
    } catch (err) {
      // 409: la clave de este intento ya se usó (p. ej. el cobro anterior caducó): un intento nuevo
      if (err.status === 409 && !reintento) {
        store.olvidarPagoEnCurso();
        return irAPagar(cliente, true);
      }
      setCargando(false);
      if (err.status === 422 || err.status === 503) App.app.refrescarCarta();
      if (err.campos && marcarCamposDelServidor(err.campos)) return;
      mostrarError(err.message || "No se ha podido iniciar el pago. No se ha realizado ningún cargo.");
    }
  }

  const NOMBRES_CAMPO = { nombre: "El nombre", email: "El correo electrónico", telefono: "El teléfono", lineas: "La cesta" };

  /** Marca en el formulario los campos que el servidor ha rechazado. Devuelve true si marcó alguno. */
  function marcarCamposDelServidor(campos) {
    const mensajes = [];
    let primero = null;
    Object.entries(campos).forEach(([campo, motivo]) => {
      const texto = `${NOMBRES_CAMPO[campo] || campo}: ${motivo}.`;
      mensajes.push(texto);
      const input = el.form.elements[campo];
      const nota = qs(`[data-error-campo="${campo}"]`, el.form);
      if (input) { input.classList.add("is-invalid"); input.setAttribute("aria-invalid", "true"); primero = primero || input; }
      if (nota) { nota.textContent = texto; nota.hidden = false; }
    });
    if (!mensajes.length) return false;
    mostrarError(mensajes.join(" "), !primero);
    if (primero) primero.focus();
    return true;
  }

  function mostrarError(mensaje, enfocar = true) {
    el.error.textContent = mensaje;
    el.error.hidden = false;
    if (enfocar) el.error.focus();
  }

  function setCargando(activo) {
    procesando = activo;
    el.payBtn.classList.toggle("is-loading", activo);
    el.payBtn.disabled = activo;
    el.payBtn.setAttribute("aria-busy", String(activo));
    if (activo) el.payLabel.textContent = "Abriendo el pago seguro…";
    else render();
  }

  function onEnter() {
    // Al volver de la pasarela con «atrás» (bfcache) el botón no debe seguir cargando
    if (procesando) setCargando(false);
    // Vuelve de la página de pago sin pagar: el próximo «Ir a pagar» será un pago nuevo, con su
    // tiempo desde cero (el anterior se cierra solo al acabar su tiempo)
    if (store.getPagoEnCurso()) store.olvidarPagoEnCurso();
    render();
    el.error.hidden = true;
  }

  // Si el navegador restaura esta página desde su caché al pulsar «atrás» en la pasarela
  window.addEventListener("pageshow", (e) => { if (e.persisted && procesando) setCargando(false); });

  return { init, onEnter };
})();
