/**
 * store.js — Estado de la interfaz: carta, cesta y último pedido.
 *
 * - La carta llega del backend (GET /api/carta) con la disponibilidad de este momento.
 * - La cesta, el pago en curso y el justificante se guardan en sessionStorage (solo esta
 *   pestaña, hasta cerrarla) para no perderlos al recargar ni al ir y volver de la página de
 *   pago de la pasarela. No hacen falta cookies.
 */
window.App = window.App || {};

App.store = (function () {
  const { toCents } = App.utils;
  const CLAVE_STORAGE = "sr-pedidos:v1";

  /** Estado de la carta: "cargando" | "ok" | "error" */
  let estadoCarta = "cargando";
  let carta = null;                 // respuesta de /api/carta
  let productosPorId = new Map();   // id -> producto (con categoria)
  let versionCarta = 0;

  /** productoId -> cantidad */
  const lineas = new Map();
  let ultimoPedido = null;
  let claveIdempotencia = null;
  /** Cobro iniciado en la pasarela, pendiente de confirmar al volver (id de la sesión de pago). */
  let pagoEnCurso = null;
  const listeners = new Set();

  // ---------- Persistencia (sessionStorage; si no está disponible, solo memoria) ----------
  function guardar() {
    try {
      sessionStorage.setItem(CLAVE_STORAGE, JSON.stringify({
        lineas: Array.from(lineas),
        ultimoPedido,
        claveIdempotencia,
        pagoEnCurso
      }));
    } catch (e) { /* almacenamiento bloqueado: se sigue en memoria */ }
  }

  function restaurar() {
    try {
      const datos = JSON.parse(sessionStorage.getItem(CLAVE_STORAGE) || "null");
      if (!datos) return;
      (datos.lineas || []).forEach(([id, cantidad]) => {
        if (Number.isInteger(id) && cantidad > 0) lineas.set(id, Math.min(cantidad, 99));
      });
      if (datos.ultimoPedido) {
        ultimoPedido = {
          ...datos.ultimoPedido,
          fechaPedido: new Date(datos.ultimoPedido.fechaPedido),
          recogidaEstimada: datos.ultimoPedido.recogidaEstimada ? new Date(datos.ultimoPedido.recogidaEstimada) : null
        };
      }
      claveIdempotencia = datos.claveIdempotencia || null;
      pagoEnCurso = typeof datos.pagoEnCurso === "string" ? datos.pagoEnCurso : null;
    } catch (e) { /* datos corruptos o almacenamiento bloqueado: se empieza de cero */ }
  }

  function notify() { guardar(); listeners.forEach((fn) => fn()); }
  function subscribe(fn) { listeners.add(fn); return () => listeners.delete(fn); }

  /** Cualquier cambio en la cesta es un intento de pago distinto: nueva clave. */
  function cestaCambiada() { claveIdempotencia = null; notify(); }

  // ---------- Carta ----------
  function aplicarCarta(respuesta) {
    carta = respuesta;
    productosPorId = new Map();
    carta.categorias.forEach((c) => c.productos.forEach((p) => productosPorId.set(p.id, { ...p, categoria: c })));
    estadoCarta = "ok";
    versionCarta++;
    notify();
  }

  function marcarErrorCarta() {
    if (estadoCarta === "ok") return;   // si ya había carta, se conserva la última conocida
    estadoCarta = "error";
    versionCarta++;
    notify();
  }

  /** Marca productos como no disponibles con el motivo que indicó el servidor al pagar. */
  function marcarNoDisponibles(lista) {
    lista.forEach(({ productoId, motivo }) => {
      const p = productosPorId.get(productoId);
      if (p) { p.disponibleAhora = false; p.motivoNoDisponible = motivo; }
    });
    versionCarta++;
    notify();
  }

  /** Texto corto para un producto que no se puede pedir ahora (`faltan`: ingredientes agotados). */
  function etiquetaNoDisponible(motivo, faltan) {
    if (motivo === "SOLO_NOCHE") {
      if (!carta) return "Solo de noche";
      const dias = carta.nocheDias ? carta.nocheDias.charAt(0).toUpperCase() + carta.nocheDias.slice(1) + " " : "";
      return `${dias}desde las ${carta.nocheDesde}`;
    }
    if (motivo === "FUERA_DE_HORARIO") return "Fuera de horario";
    if (motivo === "FALTA_INGREDIENTE") {
      return faltan && faltan.length ? "Sin " + faltan.map((f) => f.toLowerCase()).join(", ") : "Falta un componente";
    }
    return "Agotado";
  }

  // ---------- Cesta ----------
  function add(productoId) {
    const p = productosPorId.get(productoId);
    if (!p || !p.disponibleAhora || !pedidosOnlineActivos()) return;
    lineas.set(productoId, (lineas.get(productoId) || 0) + 1);
    cestaCambiada();
  }

  function setQty(productoId, cantidad) {
    if (cantidad <= 0) lineas.delete(productoId);
    else lineas.set(productoId, Math.min(cantidad, 99));
    cestaCambiada();
  }

  function remove(productoId) { lineas.delete(productoId); cestaCambiada(); }
  function clear() { lineas.clear(); cestaCambiada(); }

  /**
   * Líneas de la cesta. Las que no se pueden pedir ahora (agotadas o fuera de horario)
   * se muestran, pero su subtotal es 0: no cuentan para el total ni se envían al pagar.
   * Mientras la carta no ha cargado, la cesta se considera vacía de cara a mostrarla.
   */
  function items() {
    if (estadoCarta !== "ok") return [];
    return Array.from(lineas, ([id, cantidad]) => {
      const producto = productosPorId.get(id)
        || { id, nombre: "Producto retirado del catálogo", precioUnitario: 0, disponibleAhora: false, motivoNoDisponible: "AGOTADO" };
      const noDisponible = !producto.disponibleAhora;
      const precioCents = toCents(producto.precioUnitario);
      return {
        producto, cantidad, noDisponible,
        motivo: noDisponible ? producto.motivoNoDisponible : null,
        faltan: producto.ingredientesAgotados || [],
        precioCents,
        subtotalCents: noDisponible ? 0 : precioCents * cantidad
      };
    });
  }

  function count() { let n = 0; lineas.forEach((c) => { n += c; }); return n; }
  function totalCents() { return items().reduce((acc, it) => acc + it.subtotalCents, 0); }
  function isEmpty() { return lineas.size === 0; }
  function hayDisponibles() { return items().some((it) => !it.noDisponible); }

  // ---------- Servicio online (lo controla el personal desde el panel) ----------
  function pedidosOnlineActivos() { return !carta || carta.pedidosOnlineActivos !== false; }
  function tiempoEsperaMin() { return carta ? carta.tiempoEsperaMin : null; }
  /** Se puede ir a pagar: servicio activo y algo disponible en la cesta. */
  function puedePagar() { return pedidosOnlineActivos() && hayDisponibles(); }

  // ---------- Pago ----------
  /** Líneas para la API: solo lo que el cliente ve como disponible (lo que acepta pagar). */
  function lineasParaApi() {
    return items().filter((it) => !it.noDisponible).map((it) => ({ productoId: it.producto.id, cantidad: it.cantidad }));
  }

  /** Identificador de este intento de pago; se reutiliza en los reintentos de la misma cesta. */
  function getClaveIdempotencia() {
    if (!claveIdempotencia) {
      claveIdempotencia = crypto.randomUUID ? crypto.randomUUID() : uuidFallback();
      guardar();
    }
    return claveIdempotencia;
  }

  function uuidFallback() {
    const b = crypto.getRandomValues(new Uint8Array(16));
    b[6] = (b[6] & 0x0f) | 0x40; b[8] = (b[8] & 0x3f) | 0x80;
    const h = Array.from(b, (x) => x.toString(16).padStart(2, "0")).join("");
    return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
  }

  /** Recuerda el cobro iniciado para confirmarlo al volver de la pasarela. */
  function guardarPagoEnCurso(sesionId) { pagoEnCurso = sesionId; guardar(); }
  function getPagoEnCurso() { return pagoEnCurso; }
  /** El pago no se completó: se olvida y el siguiente intento será un cobro nuevo (clave nueva). */
  function olvidarPagoEnCurso() { pagoEnCurso = null; claveIdempotencia = null; guardar(); }

  const METODOS_PAGO = { TARJETA: "Tarjeta", APPLE_PAY: "Apple Pay", GOOGLE_PAY: "Google Pay", BIZUM: "Bizum", LINK: "Link (tarjeta guardada en Stripe)" };

  /**
   * Guarda el justificante devuelto por el backend (importes y nombres son los
   * registrados en la base de datos, no los del navegador).
   */
  function guardarPedidoConfirmado(resp) {

    // No incluidos = lo que ya no estaba disponible en la cesta al pagar (no se envió) + lo que
    // detectó el servidor. Manda el servidor: un producto que está en el pedido nunca sale como
    // «no incluido», aunque al volver de la pasarela la carta ya lo muestre agotado (p. ej. Bizum,
    // que se cobra al momento y entra entero aunque algo se agote mientras se paga).
    const enElPedido = new Set(resp.lineas.map((l) => l.productoId));
    const noIncluidos = new Map();
    items().filter((it) => it.noDisponible && !enElPedido.has(it.producto.id)).forEach((it) =>
      noIncluidos.set(it.producto.id, { nombre: it.producto.nombre, motivo: it.motivo, faltan: it.faltan }));
    (resp.productosNoIncluidos || []).forEach((n) => {
      const local = productosPorId.get(n.productoId);
      noIncluidos.set(n.productoId, { nombre: local ? local.nombre : n.nombre, motivo: n.motivo,
        faltan: local ? local.ingredientesAgotados : [] });
    });

    ultimoPedido = {
      ...convertirPedido(resp),
      noIncluidos: Array.from(noIncluidos.values()).map((n) => ({ ...n, etiqueta: etiquetaNoDisponible(n.motivo, n.faltan) }))
    };
    if (resp.productosNoIncluidos && resp.productosNoIncluidos.length) marcarNoDisponibles(resp.productosNoIncluidos);
    lineas.clear();
    claveIdempotencia = null;
    pagoEnCurso = null;
    notify();
    return ultimoPedido;
  }

  /**
   * Justificante a partir de la respuesta del backend (también la del enlace «Mi pedido», que
   * no tiene nada que ver con la cesta de esta pestaña).
   */
  function convertirPedido(resp) {
    return {
      numeroPedido: resp.numeroPedido,
      codigoVerificacion: resp.codigoVerificacion,
      estado: resp.estado,
      nombreCliente: resp.nombreCliente,
      emailContacto: resp.emailContacto,
      metodoPago: METODOS_PAGO[resp.metodoPago] || (resp.metodoPago ? resp.metodoPago : "Pago online"),
      fechaPedido: new Date(resp.fechaPedido),
      recogidaEstimada: resp.recogidaEstimada ? new Date(resp.recogidaEstimada) : null,
      detalles: resp.lineas.map((l) => ({
        producto: { id: l.productoId, nombre: l.nombre },
        cantidad: l.cantidad,
        precioCents: toCents(l.precioUnitario),
        subtotalCents: toCents(l.subtotal)
      })),
      noIncluidos: (resp.productosNoIncluidos || []).map((n) => ({
        nombre: n.nombre, motivo: n.motivo, etiqueta: etiquetaNoDisponible(n.motivo, [])
      })),
      totalCents: toCents(resp.total),
      tokenConsulta: resp.tokenConsulta || null
    };
  }

  function getUltimoPedido() { return ultimoPedido; }
  function resetPedido() { ultimoPedido = null; notify(); }

  restaurar();

  return {
    subscribe,
    // carta
    aplicarCarta, marcarErrorCarta, getCarta: () => carta, estadoCarta: () => estadoCarta,
    versionCarta: () => versionCarta, getProducto: (id) => productosPorId.get(id), etiquetaNoDisponible,
    // cesta
    add, setQty, remove, clear, items, count, totalCents, isEmpty, hayDisponibles,
    pedidosOnlineActivos, tiempoEsperaMin, puedePagar,
    // pago
    lineasParaApi, getClaveIdempotencia, guardarPagoEnCurso, getPagoEnCurso, olvidarPagoEnCurso,
    guardarPedidoConfirmado, convertirPedido, getUltimoPedido, resetPedido
  };
})();

/** Texto descriptivo de un producto (los menús muestran lo que incluyen). */
App.describir = function (p) {
  return p.incluye && p.incluye.length ? p.incluye.join(" · ") : (p.descripcion || "");
};
