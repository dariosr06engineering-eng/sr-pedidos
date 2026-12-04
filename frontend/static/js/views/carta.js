/**
 * views/carta.js — Carta de solo consulta, agrupada por categorías.
 * Usa la misma carta que el pedido online (viene del backend), así que precios y
 * disponibilidad coinciden siempre.
 */
window.App = window.App || {};
App.views = App.views || {};

App.views.carta = (function () {
  const { qs, formatEUR, toCents, escapeHtml } = App.utils;
  const store = App.store;
  const { avisos } = App.data;

  let el = {};

  function init() {
    el = { nav: qs("[data-carta-nav]"), carta: qs("[data-carta]") };

    // Navegación interna con scroll (los enlaces #ancla chocarían con el router por hash)
    el.nav.addEventListener("click", (e) => {
      const btn = e.target.closest("[data-ir]");
      if (!btn) return;
      const destino = document.getElementById("carta-" + btn.dataset.ir);
      if (!destino) return;
      // La barra de secciones solo tapa el contenido cuando está fija arriba (en el móvil no lo está)
      const fija = getComputedStyle(el.nav).position === "sticky";
      const offset = qs(".site-header").offsetHeight + (fija ? el.nav.offsetHeight : 0) + 16;
      window.scrollTo({ top: destino.getBoundingClientRect().top + window.scrollY - offset, behavior: "smooth" });
    });

    el.carta.addEventListener("click", (e) => {
      if (e.target.closest("[data-action='reintentar-carta']")) App.app.refrescarCarta();
    });

    let version = -1;
    const repintarSiCambia = () => {
      if (store.versionCarta() === version) return;
      version = store.versionCarta();
      pintar();
    };
    store.subscribe(repintarSiCambia);
    repintarSiCambia();
  }

  function pintar() {
    const estado = store.estadoCarta();
    if (estado !== "ok") {
      el.nav.innerHTML = "";
      el.carta.innerHTML = estado === "cargando"
        ? `<div class="skeleton-list" aria-busy="true" aria-label="Cargando el catálogo"><span class="skeleton"></span><span class="skeleton"></span><span class="skeleton"></span></div><p class="grid-message grid-message--quiet">Cargando el catálogo… Si el servidor de la demo estaba en reposo, puede tardar hasta un minuto.</p>`
        : `<p class="grid-message">No se ha podido cargar el catálogo. Comprueba tu conexión.
            <button type="button" class="btn btn--ghost" data-action="reintentar-carta">Reintentar</button></p>`;
      return;
    }

    const carta = store.getCarta();
    el.nav.innerHTML = carta.categorias.map((c) =>
      `<button type="button" class="category-tab" data-ir="${escapeHtml(c.id)}">${escapeHtml(((c.emoji || "") + " " + c.nombre).trim())}</button>`
    ).join("") + (carta.extras.length ? `<button type="button" class="category-tab" data-ir="extras">Extras</button>` : "");

    const provisionales = App.data.mostrarAlergenos && carta.categorias.some((c) => c.productos.some((p) => !p.alergenosConfirmados));
    el.carta.innerHTML = (provisionales ? `<p class="carta-aviso-alergenos" role="note">⚠️ La información de alérgenos es provisional y está pendiente de confirmar por el local. Si tienes alguna alergia o intolerancia, pregúntanos antes de pedir.</p>` : "") +
      carta.categorias.map((c) => renderCategoria(c, carta)).join("") +
      renderExtras(carta.extras) + renderAvisos();
  }

  const etiqueta = (p) => (p.disponibleAhora || p.motivoNoDisponible === "SOLO_NOCHE" || p.motivoNoDisponible === "FUERA_DE_HORARIO")
    ? ""   // en la carta, el horario ya lo indica la sección
    : ` <span class="badge-agotado">${escapeHtml(store.etiquetaNoDisponible(p.motivoNoDisponible, p.ingredientesAgotados))}</span>`;

  function renderCategoria(c, carta) {
    const esMenu = c.productos.some((p) => p.incluye && p.incluye.length);
    const cuerpo = esMenu
      ? `<ul class="menu-cards">${c.productos.map(renderMenu).join("")}</ul>`
      : `<ul class="carta-list">${c.productos.map(renderItem).join("")}</ul>`;

    return `
      <section class="carta-section" id="carta-${escapeHtml(c.id)}" aria-labelledby="carta-h-${escapeHtml(c.id)}">
        <header class="carta-section__header">
          <h2 id="carta-h-${escapeHtml(c.id)}" class="carta-section__title">${c.emoji ? `<span aria-hidden="true">${escapeHtml(c.emoji)}</span> ` : ""}${escapeHtml(c.nombre)}</h2>
          ${c.nota && !c.abiertaFueraDeHorario
            ? `<p class="carta-badge">${c.franja ? App.utils.FRANJAS[c.franja].icono + " " : ""}${escapeHtml(c.nota)}${c.horario ? ` Horario: ${escapeHtml(c.horario)}.` : ""}</p>` : ""}
          ${c.detalle ? `<p class="carta-section__detail">${escapeHtml(c.detalle)}</p>` : ""}
        </header>
        ${cuerpo}
      </section>`;
  }

  const alergenos = (p) => {
    const texto = App.utils.textoAlergenos(p);
    return texto ? `<p class="carta-alergenos">${escapeHtml(texto)}</p>` : "";
  };

  function renderMenu(p) {
    return `
      <li class="menu-card">
        <h3 class="menu-card__name">${escapeHtml(p.nombre)}${etiqueta(p)}</h3>
        <ul class="menu-card__list">${(p.incluye || []).map((i) => `<li>${escapeHtml(i)}</li>`).join("")}</ul>
        ${alergenos(p)}
        <p class="menu-card__price">${formatEUR(toCents(p.precioUnitario))}</p>
      </li>`;
  }

  function renderItem(p) {
    return `
      <li class="carta-item">
        <div class="carta-item__line">
          <h3 class="carta-item__name">${escapeHtml(p.nombre)}${etiqueta(p)}</h3>
          <span class="carta-item__dots" aria-hidden="true"></span>
          <span class="carta-item__price">${formatEUR(toCents(p.precioUnitario))}</span>
        </div>
        ${p.descripcion ? `<p class="carta-item__desc">${escapeHtml(p.descripcion)}</p>` : ""}
        ${alergenos(p)}
      </li>`;
  }

  function renderExtras(extras) {
    if (!extras.length) return "";
    return `
      <section class="carta-section" id="carta-extras" aria-labelledby="carta-h-extras">
        <header class="carta-section__header">
          <h2 id="carta-h-extras" class="carta-section__title">Extras</h2>
        </header>
        <ul class="extras-grid">
          ${extras.map((x) => `
            <li class="extra">
              <span>${escapeHtml(x.nombre)}</span>
              <span class="extra__price">${formatEUR(toCents(x.precio))}</span>
            </li>`).join("")}
        </ul>
      </section>`;
  }

  function renderAvisos() {
    return `
      <div class="carta-avisos">
        <ul>${avisos.map((a) => `<li>${escapeHtml(a)}</li>`).join("")}</ul>
      </div>`;
  }

  return { init };
})();
