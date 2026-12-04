/**
 * utils.js — Utilidades de presentación compartidas por las vistas.
 */
window.App = window.App || {};

App.utils = (function () {
  const eur = new Intl.NumberFormat("es-ES", { style: "currency", currency: "EUR" });
  // Las horas se muestran siempre en hora del local (España peninsular)
  const fecha = new Intl.DateTimeFormat("es-ES", { dateStyle: "long", timeStyle: "short", timeZone: "Europe/Madrid" });
  const hora = new Intl.DateTimeFormat("es-ES", { hour: "2-digit", minute: "2-digit", timeZone: "Europe/Madrid" });

  /** Trabaja en céntimos para evitar errores de coma flotante. */
  function toCents(value) { return Math.round(value * 100); }
  function formatEUR(cents) { return eur.format(cents / 100); }
  function formatDate(date) { return fecha.format(date); }
  function formatHora(date) { return hora.format(date); }

  /** Nombres de los 14 alérgenos de declaración obligatoria (Reglamento UE 1169/2011). */
  const ALERGENOS = {
    GLUTEN: "gluten", CRUSTACEOS: "crustáceos", HUEVO: "huevo", PESCADO: "pescado",
    CACAHUETES: "cacahuetes", SOJA: "soja", LACTEOS: "lácteos", FRUTOS_CASCARA: "frutos de cáscara",
    APIO: "apio", MOSTAZA: "mostaza", SESAMO: "sésamo", SULFITOS: "sulfitos",
    ALTRAMUCES: "altramuces", MOLUSCOS: "moluscos"
  };

  /** Franjas horarias de las secciones (categoria.franja): icono y textos. */
  const FRANJAS = {
    MANANA: { icono: "☀️", tag: "Solo mañanas", badge: "solo mañana" },
    TARDE: { icono: "🌤️", tag: "Solo tardes", badge: "solo tarde" },
    NOCHE: { icono: "🌙", tag: "Solo noches", badge: "solo noche" }
  };

  /** Texto de alérgenos de un producto, p. ej. "Alérgenos: gluten, huevo (provisional)". */
  /** Texto de alérgenos del producto, o "" si la web no los muestra (App.data.mostrarAlergenos). */
  function textoAlergenos(p) {
    if (!(window.App && App.data && App.data.mostrarAlergenos)) return "";
    const lista = (p.alergenos || []).map((c) => ALERGENOS[c] || c.toLowerCase());
    const base = lista.length ? "Alérgenos: " + lista.join(", ") : "Sin alérgenos declarados";
    return p.alergenosConfirmados ? base : base + " (provisional)";
  }

  function escapeHtml(str) {
    return String(str).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  const qs = (sel, root = document) => root.querySelector(sel);
  const qsa = (sel, root = document) => Array.from(root.querySelectorAll(sel));

  /** Nombre de cada estado de pedido (lo usan el justificante y el panel). */
  const ESTADOS_PEDIDO = {
    PENDIENTE_PAGO: "Pendiente de pago", PAGADO: "Pagado", EN_PREPARACION: "En preparación", LISTO: "Listo para recoger",
    ENTREGADO: "Entregado", CANCELADO: "Cancelado"
  };

  return { toCents, formatEUR, formatDate, formatHora, textoAlergenos, escapeHtml, qs, qsa, ESTADOS_PEDIDO, FRANJAS };
})();
