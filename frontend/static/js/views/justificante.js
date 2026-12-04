/**
 * views/justificante.js — Ticket con desglose, nº de pedido, fecha y hora y código de recogida.
 *
 * Se abre en el enlace del pedido, #/mi-pedido/<token>, que el cliente puede guardar para volver
 * a verlo si cierra la página o pierde el justificante. El pedido se pide al backend
 * (GET /api/pedidos/<token>), así que también muestra el estado actual (p. ej. «Entregado»).
 * Si es el pedido que se acaba de pagar en esta pestaña, se muestra al momento con la copia
 * guardada y después se actualiza.
 */
window.App = window.App || {};
App.views = App.views || {};

App.views.justificante = (function () {
  const { qs, formatEUR, formatDate, escapeHtml, ESTADOS_PEDIDO } = App.utils;
  const LEAD = "Guarda este justificante: lo necesitarás para recoger tu pedido.";
  let el = {};
  /** Para ignorar respuestas de una visita anterior si se cambia de pedido rápido. */
  let peticion = 0;

  function init() {
    el = {
      badge: qs("[data-ticket-badge]"),
      titulo: qs("[data-ticket-titulo]"),
      lead: qs("[data-ticket-lead]"),
      ticket: qs("[data-ticket]"),
      error: qs("[data-ticket-error]"),
      acciones: qs("[data-ticket-acciones]"),
      enlace: qs("[data-ticket-enlace]"),
      enlaceUrl: qs("[data-ticket-enlace-url]"),
      enlaceEstado: qs("[data-ticket-enlace-estado]"),
      email: qs("[data-ticket-email]"),
      number: qs("[data-ticket-number]"),
      date: qs("[data-ticket-date]"),
      code: qs("[data-ticket-code]"),
      name: qs("[data-ticket-name]"),
      status: qs("[data-ticket-status]"),
      payment: qs("[data-ticket-payment]"),
      lines: qs("[data-ticket-lines]"),
      total: qs("[data-ticket-total]"),
      local: qs("[data-ticket-local]"),
      agotados: qs("[data-ticket-agotados]"),
      eta: qs("[data-ticket-eta]")
    };
    const { local } = App.data;
    el.local.textContent = local.nombre;
    el.enlaceUrl.addEventListener("focus", () => el.enlaceUrl.select());
  }

  /** Qué se ve: "ticket" (el pedido), "cargando" o "error". */
  function modo(m, { titulo, lead, reciente = false } = {}) {
    el.ticket.hidden = m !== "ticket";
    el.acciones.hidden = m !== "ticket";
    el.error.hidden = m !== "error";
    el.badge.hidden = !(m === "ticket" && reciente);
    if (titulo) el.titulo.textContent = titulo;
    el.lead.textContent = lead || "";
    if (m !== "ticket") el.enlace.hidden = true;
  }

  function pintar(p, reciente) {
    modo("ticket", { titulo: reciente ? "¡Pedido confirmado!" : "Tu pedido", lead: LEAD, reciente });

    el.email.textContent = p.emailContacto || "";
    el.number.textContent = p.numeroPedido;
    el.date.textContent = "Pedido el " + formatDate(p.fechaPedido);
    el.eta.hidden = !p.recogidaEstimada || p.estado === "ENTREGADO";
    el.eta.textContent = p.recogidaEstimada
      ? "Recógelo a partir de las " + App.utils.formatHora(p.recogidaEstimada) + " (aprox.)"
      : "";
    el.code.textContent = p.codigoVerificacion;
    el.code.setAttribute("aria-label", "Código " + p.codigoVerificacion.split("").join(" "));
    el.name.textContent = p.nombreCliente;
    el.status.textContent = ESTADOS_PEDIDO[p.estado] || p.estado;
    el.payment.textContent = p.metodoPago;
    el.total.textContent = formatEUR(p.totalCents);

    const noIncluidos = p.noIncluidos || [];
    el.agotados.hidden = noIncluidos.length === 0;
    el.agotados.textContent = noIncluidos.length
      ? "No incluidos en el pedido (no se te han cobrado): " +
        noIncluidos.map((n) => `${n.nombre} (${n.etiqueta.toLowerCase()})`).join(", ") + "."
      : "";

    el.lines.innerHTML = p.detalles.map(({ producto, cantidad, precioCents, subtotalCents }) => `
      <tr>
        <td>${escapeHtml(producto.nombre)}</td>
        <td class="num">${escapeHtml(cantidad)}</td>
        <td class="num">${formatEUR(precioCents)}</td>
        <td class="num">${formatEUR(subtotalCents)}</td>
      </tr>`).join("");

    // Enlace para volver a ver el pedido
    el.enlace.hidden = !p.tokenConsulta;
    if (p.tokenConsulta) {
      el.enlaceUrl.value = location.origin + location.pathname + "#/mi-pedido/" + p.tokenConsulta;
      el.enlaceEstado.textContent = "";
    }
  }

  /** @param {string|null} token  el de #/mi-pedido/<token> (null en #/justificante de pedidos antiguos) */
  async function onEnter(token) {
    const propio = App.store.getUltimoPedido();
    const reciente = !!propio && (!token || propio.tokenConsulta === token);
    if (!token) { if (propio) pintar(propio, true); return; }

    if (reciente) pintar(propio, true);
    else modo("cargando", { titulo: "Tu pedido", lead: "Cargando tu pedido…" });

    const n = ++peticion;
    try {
      const resp = await App.api.consultarPedido(token);
      if (n !== peticion) return;
      const p = App.store.convertirPedido(resp);
      // La copia de esta pestaña explica mejor lo que no entró (p. ej. «Sin Componente 12»)
      if (reciente && propio.noIncluidos && propio.noIncluidos.length) p.noIncluidos = propio.noIncluidos;
      pintar(p, reciente);
    } catch (e) {
      if (n !== peticion || reciente) return;   // si ya se ve la copia de esta pestaña, se deja
      modo("error", {
        titulo: "No encontramos tu pedido",
        lead: e.status === 404 ? e.message
          : "No se ha podido cargar tu pedido. Comprueba tu conexión y recarga la página."
      });
    }
  }

  async function copiarEnlace() {
    const url = el.enlaceUrl.value;
    try {
      await navigator.clipboard.writeText(url);
      el.enlaceEstado.textContent = "✓ Enlace copiado. Guárdalo donde quieras (notas, favoritos…).";
    } catch (e) {
      // Sin permiso para el portapapeles: se selecciona para copiarlo a mano
      el.enlaceUrl.focus();
      el.enlaceUrl.select();
      el.enlaceEstado.textContent = "Selecciona el enlace y cópialo (Ctrl+C o mantén pulsado en el móvil).";
    }
  }

  return { init, onEnter, copiarEnlace };
})();
