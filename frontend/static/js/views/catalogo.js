/**
 * views/catalogo.js — Vista de pedido: filtros por categoría, rejilla de productos y cesta.
 * La carta viene del backend (store.getCarta()).
 */
window.App = window.App || {};
App.views = App.views || {};

App.views.catalogo = (function () {
  const { qs, formatEUR, toCents, escapeHtml } = App.utils;
  const store = App.store;

  let categoriaActiva;   // id de categoría; null = todas; undefined = aún sin elegir
  let el = {};

  function categorias() { const c = store.getCarta(); return c ? c.categorias : []; }

  function init() {
    el = {
      tabs: qs("[data-category-tabs]"),
      note: qs("[data-category-note]"),
      servicioOff: qs("[data-servicio-inactivo]"),
      espera: qs("[data-espera-texto]"),
      grid: qs("[data-product-grid]"),
      list: qs("[data-cart-list]"),
      empty: qs("[data-cart-empty]"),
      totals: qs("[data-cart-totals]"),
      subtotal: qs("[data-cart-subtotal]"),
      total: qs("[data-cart-total]"),
      checkoutBtn: qs('[data-action="go-checkout"]'),
      count: qs("[data-cart-count]"),
      toggle: qs(".cart-toggle"),
      bar: qs("[data-cart-bar]"),
      barCount: qs("[data-cart-bar-count]"),
      barTotal: qs("[data-cart-bar-total]")
    };

    el.tabs.addEventListener("click", (e) => {
      const btn = e.target.closest("[data-categoria]");
      if (!btn) return;
      const id = btn.dataset.categoria;
      categoriaActiva = id === "all" ? null : Number(id);
      renderTabs();
      renderGrid();
    });

    el.grid.addEventListener("click", (e) => {
      if (e.target.closest("[data-action='reintentar-carta']")) return App.app.refrescarCarta();
      const btn = e.target.closest("[data-add]");
      if (!btn) return;
      store.add(Number(btn.dataset.add));
      bumpCounter();
    });

    el.list.addEventListener("click", (e) => {
      const btn = e.target.closest("[data-qty], [data-remove]");
      if (!btn) return;
      const id = Number(btn.dataset.id);
      if (btn.dataset.remove !== undefined) return store.remove(id);
      const linea = store.items().find((it) => it.producto.id === id);
      if (linea) store.setQty(id, linea.cantidad + Number(btn.dataset.qty));
    });

    store.subscribe(renderCart);
    // La rejilla solo se repinta si cambia la carta (no en cada "Añadir", para no perder el foco)
    let version = -1;
    const repintarSiCambia = () => {
      if (store.versionCarta() === version) return;
      version = store.versionCarta();
      renderServicio();
      renderTabs();
      renderGrid();
    };
    store.subscribe(repintarSiCambia);
    repintarSiCambia();
    renderCart();
  }

  /** Aviso de servicio desactivado y tiempo de espera (los controla el personal desde el panel). */
  function renderServicio() {
    const ok = store.estadoCarta() === "ok";
    el.servicioOff.hidden = !ok || store.pedidosOnlineActivos();
    const espera = store.tiempoEsperaMin();
    el.espera.textContent = ok && store.pedidosOnlineActivos() && espera ? ` · Listo en unos ${espera} min` : "";
  }

  function renderTabs() {
    const cats = categorias();
    if (categoriaActiva === undefined && cats.length) categoriaActiva = cats[0].id;
    if (categoriaActiva && !cats.some((c) => c.id === categoriaActiva)) categoriaActiva = cats.length ? cats[0].id : null;

    const tab = (id, nombre, activa) =>
      `<button type="button" class="category-tab" data-categoria="${escapeHtml(id)}" aria-pressed="${activa}">${nombre}</button>`;
    el.tabs.innerHTML = cats.length
      ? cats.map((c) => tab(c.id, escapeHtml(((c.emoji || "") + " " + c.nombre).trim()), categoriaActiva === c.id)).join("") +
        tab("all", "Ver todo", categoriaActiva === null)
      : "";

    const cat = cats.find((c) => c.id === categoriaActiva);
    // Sección con franja horaria (mañana, tarde o noche): aviso con su horario, salvo si está abierta a mano
    const avisoHorario = cat && cat.franja && !cat.abiertaFueraDeHorario;
    const nota = cat && [avisoHorario ? cat.nota : null, cat.detalle].filter(Boolean).join(" ");
    el.note.hidden = !nota;
    el.note.textContent = nota ? (avisoHorario ? App.utils.FRANJAS[cat.franja].icono + " " : "") + nota +
      (avisoHorario && cat.horario ? ` Horario: ${cat.horario}.` : "") : "";
  }

  function renderGrid() {
    const estado = store.estadoCarta();
    if (estado === "cargando") {
      el.grid.innerHTML = `<li class="grid-message grid-message--quiet">Cargando el catálogo… Si el servidor de la demo estaba en reposo, puede tardar hasta un minuto.</li>` +
        `<li class="product-card product-card--skeleton" aria-hidden="true"><span class="skeleton"></span></li>`.repeat(6);
      return;
    }
    if (estado === "error") {
      el.grid.innerHTML = `<li class="grid-message">No se ha podido cargar el catálogo. Comprueba tu conexión.
        <button type="button" class="btn btn--ghost" data-action="reintentar-carta">Reintentar</button></li>`;
      return;
    }

    const visibles = categorias()
      .filter((c) => categoriaActiva === null || c.id === categoriaActiva)
      .flatMap((c) => c.productos.map((p) => ({ ...p, categoria: c })));

    const activo = store.pedidosOnlineActivos();
    el.grid.innerHTML = visibles.map((p) => {
      // Sección (o producto) con franja abierta a mano fuera de horario: no se muestra el aviso
      const c = p.categoria;
      const abiertoAMano = !c.enHorario && p.disponibleAhora;
      const franja = c.franja && App.utils.FRANJAS[c.franja];
      const tag = franja && !c.abiertaFueraDeHorario && !abiertoAMano ? `${franja.icono} ${franja.tag}` : "";
      const etiqueta = !activo ? "No disponible" : p.disponibleAhora ? "" : store.etiquetaNoDisponible(p.motivoNoDisponible, p.ingredientesAgotados);
      return `
      <li class="product-card ${p.disponibleAhora ? "" : "is-unavailable"}">
        ${p.emoji ? `
        <div class="product-card__media" aria-hidden="true">
          ${tag ? `<span class="product-card__tag">${escapeHtml(tag)}</span>` : ""}
          <span>${escapeHtml(p.emoji)}</span>
        </div>` : ""}
        <div class="product-card__body">
          ${tag && !p.emoji ? `<span class="product-card__tag product-card__tag--inline">${escapeHtml(tag)}</span>` : ""}
          <h3 class="product-card__name">${escapeHtml(p.nombre)}</h3>
          <p class="product-card__desc">${escapeHtml(App.describir(p))}</p>
          ${App.utils.textoAlergenos(p) ? `<p class="product-card__alergenos">${escapeHtml(App.utils.textoAlergenos(p))}</p>` : ""}
          <div class="product-card__footer">
            <span class="product-card__price">${formatEUR(toCents(p.precioUnitario))}</span>
            ${activo && p.disponibleAhora
              ? `<button type="button" class="btn btn--primary" data-add="${escapeHtml(p.id)}" aria-label="Añadir ${escapeHtml(p.nombre)} a la cesta">Añadir</button>`
              : `<button type="button" class="btn btn--ghost" disabled>${escapeHtml(etiqueta)}</button>`}
          </div>
        </div>
      </li>`;
    }).join("");
  }

  function renderCart() {
    const items = store.items();
    const vacio = store.isEmpty();
    const total = formatEUR(store.totalCents());

    el.empty.hidden = !vacio;
    el.totals.hidden = vacio;
    el.checkoutBtn.disabled = !store.puedePagar();
    el.count.textContent = store.count();
    el.subtotal.textContent = total;
    el.total.textContent = total;
    // Barra inferior del móvil: abre la cesta (en escritorio la cesta ya está siempre visible)
    const n = store.count();
    el.bar.hidden = vacio;
    el.barCount.textContent = n === 1 ? "1 producto" : `${n} productos`;
    el.barTotal.textContent = total;

    el.list.innerHTML = items.map(({ producto: p, cantidad, noDisponible, motivo, faltan, precioCents, subtotalCents }) => noDisponible ? `
      <li class="cart-item is-agotado">
        <div>
          <p class="cart-item__name">${escapeHtml(p.nombre)} <span class="badge-agotado">${escapeHtml(store.etiquetaNoDisponible(motivo, faltan))}</span></p>
          <p class="cart-item__unit">No se incluirá en el pedido ni se cobrará.</p>
        </div>
        <p class="cart-item__subtotal">—</p>
        <div class="cart-item__actions">
          <span class="cart-item__unit">${escapeHtml(cantidad)} ud.</span>
          <button type="button" class="cart-item__remove" data-remove data-id="${escapeHtml(p.id)}">Quitar</button>
        </div>
      </li>` : `
      <li class="cart-item">
        <div>
          <p class="cart-item__name">${escapeHtml(p.nombre)}</p>
          <p class="cart-item__unit">${formatEUR(precioCents)} / ud.</p>
        </div>
        <p class="cart-item__subtotal">${formatEUR(subtotalCents)}</p>
        <div class="cart-item__actions">
          <div class="qty" role="group" aria-label="Cantidad de ${escapeHtml(p.nombre)}">
            <button type="button" class="qty__btn" data-qty="-1" data-id="${escapeHtml(p.id)}" aria-label="Quitar uno de ${escapeHtml(p.nombre)}">−</button>
            <span class="qty__value">${escapeHtml(cantidad)}</span>
            <button type="button" class="qty__btn" data-qty="1" data-id="${escapeHtml(p.id)}" aria-label="Añadir uno de ${escapeHtml(p.nombre)}">+</button>
          </div>
          <button type="button" class="cart-item__remove" data-remove data-id="${escapeHtml(p.id)}">Eliminar</button>
        </div>
      </li>`).join("");
  }

  function bumpCounter() {
    el.toggle.classList.remove("is-bump");
    void el.toggle.offsetWidth; // reinicia la animación
    el.toggle.classList.add("is-bump");
  }

  return { init };
})();
