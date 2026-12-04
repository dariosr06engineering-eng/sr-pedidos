/**
 * panel.js — Panel del personal del local.
 *
 * - Pedidos de hoy (se refrescan solos) y botón "Marcar entregado" (los pedidos registrados en el
 *   panel, pendientes de pago, se cobran al entregarlos: efectivo o tarjeta).
 * - Registrar pedidos por teléfono o en el mostrador (se pagan al recogerlos).
 * - Ventas: gráfico de barras (SVG, sin librerías) por días, semanas, meses o años; al tocar una
 *   barra, el dinero vendido y las unidades de cada producto de ese periodo.
 * - Productos disponibles / agotados.
 * - Servicio de pedidos online activo/inactivo y tiempo medio de espera.
 *
 * Seguridad: sesión con cookie HttpOnly (la gestiona el navegador) y token CSRF: el servidor
 * lo deja en la cookie XSRF-TOKEN y aquí se reenvía en la cabecera X-XSRF-TOKEN en cada
 * petición que cambia datos.
 */
(function () {
  const { qs, qsa, formatEUR, toCents, formatHora, escapeHtml, FRANJAS } = App.utils;

  const { peticion } = App.http;
  const REFRESCO_MS = 20000;
  const MOTIVOS = { AGOTADO: "agotado", SOLO_NOCHE: "fuera de horario", FUERA_DE_HORARIO: "fuera de horario", FALTA_INGREDIENTE: "falta un componente" };
  const ORIGENES = { ONLINE: "🌐 Web", TELEFONO: "📞 Teléfono", LOCAL: "🏪 Local" };
  const METODOS = {
    TARJETA: "Tarjeta (web)", APPLE_PAY: "Apple Pay (web)", GOOGLE_PAY: "Google Pay (web)", BIZUM: "Bizum (web)", LINK: "Link (web)",
    EFECTIVO: "Efectivo", TARJETA_LOCAL: "Tarjeta (en el local)"
  };

  let pedidos = [];
  let filtro = "pendientes";
  let config = null;
  let temporizador = null;

  // ---------------------------------------------------------------- API

  function leerCookie(nombre) {
    const m = document.cookie.match(new RegExp("(?:^|; )" + nombre + "=([^;]*)"));
    return m ? decodeURIComponent(m[1]) : null;
  }

  /** Petición al panel: con la cookie de sesión y, si cambia datos, el token CSRF. */
  async function api(ruta, { method = "GET", body } = {}) {
    const headers = {};
    if (method !== "GET") {
      if (!leerCookie("XSRF-TOKEN")) await peticion("/panel/sesion", { credentials: "include" }).catch(() => null);
      headers["X-XSRF-TOKEN"] = leerCookie("XSRF-TOKEN") || "";
    }
    try {
      return await peticion(ruta, { method, headers, body, credentials: "include", sinConexion: "No hay conexión con el servidor." });
    } catch (e) {
      if (e.status === 401 && ruta !== "/panel/login") { mostrarLogin(); throw new Error("La sesión ha caducado. Vuelve a entrar."); }
      if (e.status === 403) throw new Error("La página ha caducado. Recárgala e inténtalo de nuevo.");
      throw e;
    }
  }

  // ---------------------------------------------------------------- Pantallas

  function mostrarLogin() {
    clearInterval(temporizador);
    qs('[data-pantalla="app"]').hidden = true;
    qs('[data-pantalla="login"]').hidden = false;
    qs("#usuario").focus();
  }

  /**
   * Rol de la sesión: el semi-administrador puede todo menos entregar pedidos y encender o apagar
   * los pedidos online (el servidor también lo impide: 403). Aquí solo se ocultan esos botones.
   */
  let esAdmin = true;

  async function mostrarApp(usuario, rol) {
    esAdmin = rol !== "SEMIADMIN";
    qs('[data-pantalla="login"]').hidden = true;
    qs('[data-pantalla="app"]').hidden = false;
    qs("[data-usuario]").textContent = esAdmin ? usuario : `${usuario} · semi-admin`;
    await Promise.all([cargarPedidos(), cargarConfig()]);
    clearInterval(temporizador);
    temporizador = setInterval(() => { if (!document.hidden) cargarPedidos(); }, REFRESCO_MS);
  }

  // Al volver a la pestaña (o encender la tablet) se actualiza al momento, sin esperar 20 s
  document.addEventListener("visibilitychange", () => {
    if (!document.hidden && !qs('[data-pantalla="app"]').hidden) cargarPedidos();
  });

  function aviso(texto, tipo = "error") {
    const el = qs("[data-aviso]");
    el.textContent = texto;
    el.dataset.tipo = tipo;
    el.hidden = !texto;
    if (texto && tipo === "ok") setTimeout(() => { if (el.textContent === texto) el.hidden = true; }, texto.length > 80 ? 8000 : 3000);
  }

  // ---------------------------------------------------------------- Login

  qs("[data-login-form]").addEventListener("submit", async (e) => {
    e.preventDefault();
    const err = qs("[data-login-error]");
    const btn = qs("[data-login-button]");
    err.hidden = true;
    btn.disabled = true;
    try {
      const r = await api("/panel/login", {
        method: "POST",
        body: { usuario: qs("#usuario").value.trim(), password: qs("#password").value }
      });
      qs("#password").value = "";
      await mostrarApp(r.usuario, r.rol);
    } catch (ex) {
      err.textContent = ex.message;
      err.hidden = false;
    } finally {
      btn.disabled = false;
    }
  });

  // ---------------------------------------------------------------- Pestañas

  qsa("[data-tab]").forEach((tab) => tab.addEventListener("click", () => {
    qsa("[data-tab]").forEach((t) => t.setAttribute("aria-pressed", String(t === tab)));
    qsa("[data-seccion]").forEach((s) => { s.hidden = s.dataset.seccion !== tab.dataset.tab; });
    aviso("");
    if (tab.dataset.tab === "productos") cargarProductos();
    if (tab.dataset.tab === "servicio") cargarConfig();
    if (tab.dataset.tab === "pedidos") cargarPedidos();
    if (tab.dataset.tab === "nuevo") cargarNuevo();
    if (tab.dataset.tab === "ventas") cargarVentas();
  }));

  function irA(seccion) {
    qs(`[data-tab="${seccion}"]`).click();
  }

  // ---------------------------------------------------------------- Pedidos

  async function cargarPedidos() {
    try {
      pedidos = await api("/panel/pedidos/hoy");
      pintarPedidos();
      qs("[data-actualizado]").textContent = "Última actualización: " + formatHora(new Date()) + ".";
    } catch (e) { aviso(e.message); }
  }

  qsa("[data-filtro]").forEach((b) => b.addEventListener("click", () => {
    filtro = b.dataset.filtro;
    qsa("[data-filtro]").forEach((x) => x.setAttribute("aria-pressed", String(x === b)));
    pintarPedidos();
  }));

  function pintarPedidos() {
    const pendientes = pedidos.filter((p) => p.estado !== "ENTREGADO" && p.estado !== "CANCELADO");
    qs("[data-count-pendientes]").textContent = pendientes.length ? pendientes.length : "";

    const lista = filtro === "pendientes" ? pendientes
      : filtro === "entregados" ? pedidos.filter((p) => p.estado === "ENTREGADO")
      : pedidos;
    // Por entregar: los más antiguos primero (orden de preparación)
    const ordenados = filtro === "pendientes" ? [...lista].reverse() : lista;

    const ul = qs("[data-lista-pedidos]");
    if (!ordenados.length) {
      ul.innerHTML = `<li class="vacio">${filtro === "pendientes" ? "No hay pedidos por entregar. 👌" : "No hay pedidos."}</li>`;
      return;
    }
    ul.innerHTML = ordenados.map((p) => {
      const entregado = p.estado === "ENTREGADO";
      const sinCobrar = p.estado === "PENDIENTE_PAGO";
      const total = formatEUR(toCents(p.total));
      const noIncl = (p.productosNoIncluidos || [])
        .map((n) => `${escapeHtml(n.nombre)} (${escapeHtml(MOTIVOS[n.motivo] || n.motivo)})`).join(", ");
      return `
      <li class="pedido ${entregado ? "is-entregado" : ""}">
        <div class="pedido__head">
          <div>
            <p class="pedido__num">${escapeHtml(p.numeroPedido)}</p>
            <p class="pedido__horas">Pedido ${formatHora(new Date(p.fechaPedido))}
              ${p.recogidaEstimada ? ` · Recogida ~${formatHora(new Date(p.recogidaEstimada))}` : ""}
              ${entregado && p.entregadoEn ? ` · Entregado ${formatHora(new Date(p.entregadoEn))}` : ""}</p>
          </div>
          <div class="pedido__codigo" aria-label="Código de recogida ${escapeHtml(p.codigoVerificacion.split("").join(" "))}">
            <span class="pedido__codigo-label">Código</span>${escapeHtml(p.codigoVerificacion)}
          </div>
        </div>
        <p class="pedido__cliente">
          <span class="pedido__origen" data-origen-pedido="${escapeHtml(p.origen)}">${escapeHtml(ORIGENES[p.origen] || p.origen)}</span>
          👤 ${escapeHtml(p.nombreCliente)}${p.telefonoContacto ? ` · 📞 ${escapeHtml(p.telefonoContacto)}` : ""}</p>
        <ul class="pedido__lineas">
          ${p.lineas.map((l) => `<li><strong>${escapeHtml(l.cantidad)}×</strong> ${escapeHtml(l.nombre)}</li>`).join("")}
        </ul>
        ${noIncl ? `<p class="pedido__noincl">No incluido (no cobrado): ${noIncl}</p>` : ""}
        <div class="pedido__foot">
          <span class="pedido__total">${total}
            <span class="pedido__pago">${sinCobrar ? "💶 Pendiente de pago" : escapeHtml(p.metodoPago ? "Pagado: " + (METODOS[p.metodoPago] || p.metodoPago) : "")}</span></span>
          ${entregado
            ? `<span class="badge-ok">✓ Entregado</span>`
            : !esAdmin
              ? `<span class="pedido__solo-admin">Lo entrega el administrador</span>`
            : sinCobrar
              ? `<div class="pedido__cobrar">
                   <button class="btn btn--primary" type="button" data-cobrar="${escapeHtml(p.numeroPedido)}" data-metodo="EFECTIVO" data-total="${escapeHtml(total)}">💶 Efectivo y entregar</button>
                   <button class="btn btn--primary" type="button" data-cobrar="${escapeHtml(p.numeroPedido)}" data-metodo="TARJETA_LOCAL" data-total="${escapeHtml(total)}">💳 Tarjeta y entregar</button>
                 </div>`
              : `<button class="btn btn--primary" type="button" data-entregar="${escapeHtml(p.numeroPedido)}">Marcar entregado</button>`}
        </div>
      </li>`;
    }).join("");
  }

  qs("[data-lista-pedidos]").addEventListener("click", async (e) => {
    const btn = e.target.closest("[data-entregar], [data-cobrar]");
    if (!btn) return;
    const numero = btn.dataset.entregar || btn.dataset.cobrar;
    const metodo = btn.dataset.metodo || null;   // solo en los pedidos pendientes de pago
    const pregunta = metodo
      ? `¿Cobrar ${btn.dataset.total} ${metodo === "EFECTIVO" ? "en efectivo" : "con tarjeta"} y entregar el pedido ${numero}?\n\nComprueba antes el nombre o el código.`
      : `¿Marcar el pedido ${numero} como entregado?\n\nComprueba antes que el código coincide.`;
    if (!confirm(pregunta)) return;
    btn.disabled = true;
    try {
      await api(`/panel/pedidos/${encodeURIComponent(numero)}/entregar`,
        metodo ? { method: "POST", body: { metodoPago: metodo } } : { method: "POST" });
      aviso(metodo ? `Pedido ${numero} cobrado (${METODOS[metodo]}) y entregado.` : `Pedido ${numero} entregado.`, "ok");
    } catch (ex) {
      // 409: ya se había entregado (desde otra pantalla o con otro clic). El aviso dice a qué hora.
      aviso(ex.message);
    }
    await cargarPedidos();   // la lista siempre vuelve a mostrar el estado real
  });

  // ---------------------------------------------------------------- Registrar pedido

  const nuevo = { origen: "TELEFONO", cantidades: new Map(), carta: null, enviando: false };

  async function cargarNuevo() {
    try {
      const [carta] = await Promise.all([api("/carta"), config ? null : cargarConfig()]);
      nuevo.carta = carta;
      // Quita de la selección lo que ya no exista en la carta
      const ids = new Set(carta.categorias.flatMap((c) => c.productos.map((p) => p.id)));
      [...nuevo.cantidades.keys()].forEach((id) => { if (!ids.has(id)) nuevo.cantidades.delete(id); });
      pintarNuevo();
    } catch (e) { aviso(e.message); }
  }

  function productoNuevo(id) {
    for (const c of nuevo.carta.categorias) {
      const p = c.productos.find((x) => x.id === id);
      if (p) return p;
    }
    return null;
  }

  /** Texto de aviso para un producto que en la web no se puede pedir ahora. */
  function avisoProducto(p) {
    if (p.disponibleAhora) return "";
    if (p.motivoNoDisponible === "FALTA_INGREDIENTE" && p.ingredientesAgotados && p.ingredientesAgotados.length) {
      return "Sin " + p.ingredientesAgotados.map((i) => i.toLowerCase()).join(", ");
    }
    return p.motivoNoDisponible === "SOLO_NOCHE" || p.motivoNoDisponible === "FUERA_DE_HORARIO" ? "Fuera de horario" : "Agotado";
  }

  function pintarNuevo() {
    if (!nuevo.carta) return;
    qs("[data-nuevo-carta]").innerHTML = nuevo.carta.categorias.map((c) => `
      <div class="card grupo">
        <h2 class="card__title">${escapeHtml(((c.emoji || "") + " " + c.nombre).trim())}</h2>
        <ul class="productos">
          ${c.productos.map((p) => {
            const cantidad = nuevo.cantidades.get(p.id) || 0;
            const nota = avisoProducto(p);
            return `
            <li class="producto">
              <span class="producto__nombre">${escapeHtml(p.nombre)}
                <span class="producto__nota">${formatEUR(toCents(p.precioUnitario))}${nota ? ` · <span class="nuevo__nodisp">⚠️ ${escapeHtml(nota)}</span>` : ""}</span></span>
              <span class="stepper" role="group" aria-label="Cantidad de ${escapeHtml(p.nombre)}">
                <button class="stepper__btn" type="button" data-menos="${escapeHtml(p.id)}" aria-label="Quitar uno" ${cantidad ? "" : "disabled"}>−</button>
                <span class="stepper__num" aria-live="polite">${cantidad}</span>
                <button class="stepper__btn" type="button" data-mas="${escapeHtml(p.id)}" aria-label="Añadir uno" ${cantidad >= 99 ? "disabled" : ""}>+</button>
              </span>
            </li>`;
          }).join("")}
        </ul>
      </div>`).join("");
    pintarResumenNuevo();
  }

  function pintarResumenNuevo() {
    if (!nuevo.carta) return;   // aún no se ha abierto «Nuevo pedido»
    const lineas = [...nuevo.cantidades.entries()].map(([id, cantidad]) => ({ producto: productoNuevo(id), cantidad }))
      .filter((l) => l.producto);
    qs("[data-nuevo-lineas]").innerHTML = lineas.length
      ? lineas.map(({ producto: p, cantidad }) => `
          <li><span><strong>${escapeHtml(cantidad)}×</strong> ${escapeHtml(p.nombre)}</span>
            <span>${formatEUR(toCents(p.precioUnitario) * cantidad)}</span></li>`).join("")
      : `<li class="nuevo__vacio">Añade productos con el botón +</li>`;

    const noDisp = lineas.filter((l) => !l.producto.disponibleAhora);
    const avisoEl = qs("[data-nuevo-aviso]");
    avisoEl.hidden = !noDisp.length;
    avisoEl.textContent = noDisp.length
      ? "⚠️ En la web no se pueden pedir ahora: " + noDisp.map((l) => `${l.producto.nombre} (${avisoProducto(l.producto).toLowerCase()})`).join(", ")
        + ". Puedes registrarlo igualmente si lo tenéis disponible."
      : "";

    const totalCents = lineas.reduce((s, l) => s + toCents(l.producto.precioUnitario) * l.cantidad, 0);
    qs("[data-nuevo-total]").textContent = formatEUR(totalCents);

    const minutos = config ? config.tiempoEsperaMin : null;
    qs("[data-nuevo-recogida]").innerHTML = minutos
      ? `Recogida hacia las <strong>${formatHora(new Date(Date.now() + minutos * 60000))}</strong> (tiempo de espera: ${minutos} min).
         Para cambiarlo, ve a <button class="link-btn" type="button" data-ir-servicio>⚙️ Servicio online</button>: cambia para todos los pedidos, también los de la web.`
      : "";
    qs("[data-nuevo-enviar]").disabled = !lineas.length || nuevo.enviando;
  }

  qs("[data-nuevo-carta]").addEventListener("click", (e) => {
    const mas = e.target.closest("[data-mas]");
    const menos = e.target.closest("[data-menos]");
    if (!mas && !menos) return;
    const id = Number((mas || menos).dataset.mas || (mas || menos).dataset.menos);
    const actual = nuevo.cantidades.get(id) || 0;
    const siguiente = Math.max(0, Math.min(99, actual + (mas ? 1 : -1)));
    if (siguiente) nuevo.cantidades.set(id, siguiente); else nuevo.cantidades.delete(id);
    pintarNuevo();
    // Mantiene el foco en el mismo botón tras repintar (uso con teclado)
    const selector = mas ? `[data-mas="${id}"]` : `[data-menos="${id}"]`;
    const boton = qs(selector);
    if (boton && !boton.disabled) boton.focus();
  });

  qsa("[data-origen]").forEach((b) => b.addEventListener("click", () => {
    nuevo.origen = b.dataset.origen;
    qsa("[data-origen]").forEach((x) => x.setAttribute("aria-pressed", String(x === b)));
  }));

  qs("[data-form-nuevo]").addEventListener("click", (e) => {
    if (e.target.closest("[data-ir-servicio]")) irA("servicio");
  });

  function vaciarNuevo() {
    nuevo.cantidades.clear();
    qs("#nuevo-nombre").value = "";
    qs("#nuevo-telefono").value = "";
    qsa("#nuevo-nombre, #nuevo-telefono").forEach((i) => i.classList.remove("is-invalid"));
    pintarNuevo();
  }

  qs("[data-nuevo-vaciar]").addEventListener("click", () => {
    if (nuevo.cantidades.size && !confirm("¿Borrar el pedido que estás preparando?")) return;
    vaciarNuevo();
  });

  qs("[data-form-nuevo]").addEventListener("submit", async (e) => {
    e.preventDefault();
    if (nuevo.enviando) return;
    const nombre = qs("#nuevo-nombre");
    const telefono = qs("#nuevo-telefono");
    nombre.classList.toggle("is-invalid", !nombre.value.trim());
    telefono.classList.toggle("is-invalid", !telefono.checkValidity());
    if (!nombre.value.trim()) { aviso("Escribe el nombre del cliente."); nombre.focus(); return; }
    if (!telefono.checkValidity()) { aviso("El teléfono solo puede llevar números, espacios y + ( ) -"); telefono.focus(); return; }
    if (!nuevo.cantidades.size) { aviso("Añade al menos un producto."); return; }

    const noDisp = [...nuevo.cantidades.keys()].map(productoNuevo).filter((p) => p && !p.disponibleAhora);
    if (noDisp.length && !confirm("Incluye productos que en la web no se pueden pedir ahora: "
        + noDisp.map((p) => `${p.nombre} (${avisoProducto(p).toLowerCase()})`).join(", ") + ".\n\n¿Registrarlo igualmente?")) return;

    nuevo.enviando = true;
    pintarResumenNuevo();
    try {
      const p = await api("/panel/pedidos", {
        method: "POST",
        body: {
          origen: nuevo.origen,
          nombre: nombre.value.trim(),
          telefono: telefono.value.trim() || null,
          lineas: [...nuevo.cantidades.entries()].map(([productoId, cantidad]) => ({ productoId, cantidad }))
        }
      });
      vaciarNuevo();
      irA("pedidos");
      aviso(`Pedido ${p.numeroPedido} registrado para ${p.nombreCliente} · código ${p.codigoVerificacion}. Se paga al recogerlo.`, "ok");
    } catch (ex) {
      if (ex.campos && ex.campos.nombre) nombre.classList.add("is-invalid");
      if (ex.campos && ex.campos.telefono) telefono.classList.add("is-invalid");
      aviso(ex.message);
    } finally {
      nuevo.enviando = false;
      pintarResumenNuevo();
    }
  });

  // ---------------------------------------------------------------- Ventas

  const ventas = { vista: "DIARIA", atras: 0, serie: null, seleccion: null };
  const NOMBRE_PERIODO = { DIARIA: "día", SEMANAL: "semana", MENSUAL: "mes", ANUAL: "año" };

  async function cargarVentas() {
    try {
      ventas.serie = await api(`/panel/ventas?vista=${ventas.vista}&atras=${ventas.atras}`);
      // Por defecto, el detalle del periodo más reciente de la pantalla
      if (ventas.seleccion === null || ventas.seleccion >= ventas.serie.puntos.length) {
        ventas.seleccion = ventas.serie.puntos.length - 1;
      }
      pintarVentas();
      await cargarDetalleVentas();
    } catch (e) { aviso(e.message); }
  }

  function pintarVentas() {
    const { puntos, resumen, hayAnteriores } = ventas.serie;
    const periodo = NOMBRE_PERIODO[ventas.vista];
    qs("[data-ventas-resumen]").innerHTML = `
      <div><dt>Total</dt><dd>${formatEUR(toCents(resumen.total))}</dd></div>
      <div><dt>Media por ${periodo}</dt><dd>${formatEUR(toCents(resumen.media))}</dd></div>
      <div><dt>Mejor ${periodo}</dt><dd>${resumen.mejor
        ? `${escapeHtml(resumen.mejor)} · ${formatEUR(toCents(resumen.totalMejor))}` : "—"}</dd></div>`;

    const anual = ventas.vista === "ANUAL";
    qs("[data-ventas-atras]").hidden = anual;
    qs("[data-ventas-adelante]").hidden = anual;
    qs("[data-ventas-atras]").disabled = !hayAnteriores;
    qs("[data-ventas-adelante]").disabled = ventas.atras === 0;
    qs("[data-ventas-rango]").textContent = `${puntos[0].etiqueta} → ${puntos[puntos.length - 1].etiqueta}`;

    const grafico = qs("[data-ventas-grafico]");
    grafico.innerHTML = graficoBarras(puntos);
    // En pantallas estrechas el gráfico se desliza de lado: se empieza viendo lo más reciente
    // (o la barra elegida)
    const elegida = grafico.querySelector(".grafico__barra.is-sel");
    grafico.scrollLeft = elegida ? Math.max(0, elegida.getBoundingClientRect().left - grafico.getBoundingClientRect().left
      + grafico.scrollLeft - grafico.clientWidth / 2) : grafico.scrollWidth;
  }

  /** Gráfico de barras en SVG. Cada barra es un botón (ratón, dedo o teclado). */
  function graficoBarras(puntos) {
    const ancho = 760, alto = 300, izq = 56, der = 12, arriba = 24, abajo = 70;
    const areaAncho = ancho - izq - der, areaAlto = alto - arriba - abajo;
    const valores = puntos.map((p) => toCents(p.total));
    const maximo = Math.max(...valores, 0);
    const escala = maximo > 0 ? niceMax(maximo) : 1000;   // céntimos
    const paso = areaAncho / puntos.length;
    const barra = Math.min(48, paso * 0.68);
    const y = (c) => arriba + areaAlto - (c / escala) * areaAlto;

    const lineas = [0, 0.25, 0.5, 0.75, 1].map((f) => {
      const c = Math.round(escala * f);
      return `<g class="grafico__eje"><line x1="${izq}" x2="${ancho - der}" y1="${y(c)}" y2="${y(c)}"/>
        <text x="${izq - 8}" y="${y(c) + 4}" text-anchor="end">${escapeHtml(formatEUR(c).replace(",00", ""))}</text></g>`;
    }).join("");

    const barras = puntos.map((p, i) => {
      const c = valores[i];
      const x = izq + paso * i + (paso - barra) / 2;
      const h = Math.max(c > 0 ? 2 : 0, (c / escala) * areaAlto);
      const cx = izq + paso * i + paso / 2;
      const sel = i === ventas.seleccion;
      const texto = `${p.etiqueta}: ${formatEUR(c)}`;
      return `<g class="grafico__barra ${sel ? "is-sel" : ""}" data-barra="${i}" role="button" tabindex="0" aria-pressed="${sel}"
                 aria-label="${escapeHtml(texto)}">
          <title>${escapeHtml(texto)}</title>
          <rect class="grafico__zona" x="${izq + paso * i}" y="${arriba}" width="${paso}" height="${areaAlto}"/>
          <rect class="grafico__rect" x="${x}" y="${y(c) - (h - (c / escala) * areaAlto)}" width="${barra}" height="${h}" rx="4"/>
          ${c > 0 ? `<text class="grafico__valor" x="${cx}" y="${y(c) - 6}" text-anchor="middle">${escapeHtml(formatEUR(c).replace(",00", ""))}</text>` : ""}
          <text class="grafico__etiqueta" transform="translate(${cx} ${alto - abajo + 16}) rotate(-35)" text-anchor="end">${escapeHtml(p.etiqueta)}</text>
        </g>`;
    }).join("");

    return `<svg class="grafico__svg" viewBox="0 0 ${ancho} ${alto}" role="group" aria-label="Ventas por ${NOMBRE_PERIODO[ventas.vista]}">
      ${lineas}${barras}</svg>`;
  }

  /** Máximo «redondo» para el eje (en céntimos): 50 €, 100 €, 200 €, 250 €, 500 €… */
  function niceMax(c) {
    const euros = c / 100;
    const base = Math.pow(10, Math.floor(Math.log10(euros)));
    const m = [1, 2, 2.5, 5, 10].find((f) => f * base >= euros);
    return Math.round(m * base * 100);
  }

  async function cargarDetalleVentas() {
    const p = ventas.serie && ventas.serie.puntos[ventas.seleccion];
    const caja = qs("[data-ventas-detalle]");
    if (!p) { caja.hidden = true; return; }
    try {
      const d = await api(`/panel/ventas/detalle?desde=${p.desde}&hasta=${p.hasta}`);
      caja.hidden = false;
      qs("[data-ventas-detalle-titulo]").textContent = `${p.etiqueta} · ${d.etiqueta}`;
      qs("[data-ventas-detalle-total]").textContent = formatEUR(toCents(d.total));
      qs("[data-ventas-detalle-lista]").innerHTML = d.productos.length
        ? d.productos.map((x) => `<tr><td>${escapeHtml(x.producto)}</td><td class="num">${escapeHtml(x.unidades)}</td></tr>`).join("")
        : `<tr><td colspan="2" class="ventas-tabla__vacio">No se vendió nada en este periodo.</td></tr>`;
    } catch (e) { aviso(e.message); }
  }

  function elegirBarra(el) {
    ventas.seleccion = Number(el.dataset.barra);
    pintarVentas();
    const nueva = qs(`[data-barra="${ventas.seleccion}"]`);
    if (nueva) nueva.focus();
    cargarDetalleVentas();
  }

  qs("[data-ventas-grafico]").addEventListener("click", (e) => {
    const b = e.target.closest("[data-barra]");
    if (b) elegirBarra(b);
  });
  qs("[data-ventas-grafico]").addEventListener("keydown", (e) => {
    const b = e.target.closest("[data-barra]");
    if (b && (e.key === "Enter" || e.key === " ")) { e.preventDefault(); elegirBarra(b); }
  });

  qsa("[data-vista]").forEach((b) => b.addEventListener("click", () => {
    ventas.vista = b.dataset.vista;
    ventas.atras = 0;
    ventas.seleccion = null;
    qsa("[data-vista]").forEach((x) => x.setAttribute("aria-pressed", String(x === b)));
    cargarVentas();
  }));
  qs("[data-ventas-atras]").addEventListener("click", () => { ventas.atras += 1; ventas.seleccion = null; cargarVentas(); });
  qs("[data-ventas-adelante]").addEventListener("click", () => {
    ventas.atras = Math.max(0, ventas.atras - 1); ventas.seleccion = null; cargarVentas();
  });

  // ---------------------------------------------------------------- Productos

  async function cargarProductos() {
    try {
      const [productos, ingredientes] = await Promise.all([api("/panel/productos"), api("/panel/ingredientes")]);
      pintarProductos(productos);
      pintarIngredientes(ingredientes);
    } catch (e) { aviso(e.message); }
  }

  function pintarIngredientes(lista) {
    qs("[data-lista-ingredientes]").innerHTML = lista.map((i) => `
      <li class="producto">
        <span class="producto__nombre ${i.disponible ? "" : "is-off"}">${escapeHtml(i.nombre)}
          <span class="producto__nota">${escapeHtml(i.productos.length)} producto${i.productos.length === 1 ? "" : "s"}</span></span>
        <label class="switch" title="${escapeHtml(i.productos.join(", "))}">
          <input type="checkbox" data-ingrediente="${escapeHtml(i.id)}" ${i.disponible ? "checked" : ""}
                 aria-label="${escapeHtml(i.nombre)}: disponible">
          <span class="switch__ui" aria-hidden="true"></span>
          <span class="switch__texto">${i.disponible ? "Hay" : "Agotado"}</span>
        </label>
      </li>`).join("");
  }

  qs("[data-lista-ingredientes]").addEventListener("change", async (e) => {
    const input = e.target.closest("[data-ingrediente]");
    if (!input) return;
    input.disabled = true;
    try {
      const lista = await api(`/panel/ingredientes/${encodeURIComponent(input.dataset.ingrediente)}/disponible`, {
        method: "PUT", body: { disponible: input.checked }
      });
      pintarIngredientes(lista);
      const i = lista.find((x) => String(x.id) === input.dataset.ingrediente);
      if (i) {
        aviso(i.disponible
          ? `${i.nombre}: disponible otra vez.`
          : `${i.nombre} agotado: no se puede pedir ${i.productos.length ? i.productos.join(", ") : "ningún producto afectado"}.`, "ok");
      }
    } catch (ex) {
      input.checked = !input.checked;
      input.disabled = false;
      aviso(ex.message);
    }
  });

  /** El interruptor indica si el producto se puede pedir AHORA (de día, un producto de una sección de noche sale apagado). */
  const seVende = (p) => p.disponible && !p.fueraDeHorario;
  const textoEstado = (p) => !p.disponible ? "Agotado" : p.fueraDeHorario ? "Fuera de horario" : "Disponible";

  function pintarProductos(productos) {
    const cont = qs("[data-lista-productos]");
    const porCategoria = new Map();
    productos.forEach((p) => {
      if (!porCategoria.has(p.categoriaId)) porCategoria.set(p.categoriaId, []);
      porCategoria.get(p.categoriaId).push(p);
    });
    cont.innerHTML = Array.from(porCategoria, ([catId, lista]) => {
      const cat = lista[0].categoria;
      const hayDisponibles = lista.some((p) => p.disponible);
      const hayAgotados = lista.some((p) => !p.disponible);
      const p0 = lista[0];
      // Secciones con franja (mañana, tarde o noche): fuera de horario "Activar todo" las abre a mano hasta las 03:00
      const franja = p0.franja && FRANJAS[p0.franja];
      const cerradaPorHorario = !!franja && !p0.seccionEnHorario && !p0.seccionAbiertaHasta;
      const estadoNoche = !franja ? ""
        : p0.seccionEnHorario ? `<p class="grupo__estado">${franja.icono} En horario ahora (${escapeHtml(p0.horarioSeccion)}).</p>`
        : p0.seccionAbiertaHasta
          ? `<p class="grupo__estado grupo__estado--abierta">🔓 Abierta fuera de horario hasta las ${escapeHtml(formatHora(new Date(p0.seccionAbiertaHasta)))}.
               <button class="link-btn" type="button" data-volver-horario="${escapeHtml(catId)}">Volver al horario</button></p>`
          : `<p class="grupo__estado">${franja.icono} Fuera de horario (${escapeHtml(p0.horarioSeccion)}). «Activar todo» la abre ahora hasta las 03:00.</p>`;
      return `
        <div class="card grupo">
          <div class="grupo__head">
            <h2 class="card__title">${escapeHtml(cat)}${franja ? ` <span class="badge-noche">${franja.icono} ${franja.badge}</span>` : ""}</h2>
            <div class="grupo__acciones">
              <button class="btn btn--sm btn--ghost" type="button" data-seccion-id="${escapeHtml(catId)}" data-seccion-nombre="${escapeHtml(cat)}"
                      data-disponible="true" ${hayAgotados || cerradaPorHorario ? "" : "disabled"}>Activar todo</button>
              <button class="btn btn--sm btn--ghost" type="button" data-seccion-id="${escapeHtml(catId)}" data-seccion-nombre="${escapeHtml(cat)}"
                      data-disponible="false" ${hayDisponibles ? "" : "disabled"}>Agotar todo</button>
            </div>
          </div>
          ${estadoNoche}
          <ul class="productos">
            ${lista.map((p) => `
              <li class="producto">
                <span class="producto__nombre ${seVende(p) ? "" : "is-off"}">${escapeHtml(p.nombre)}
                  ${p.abiertoHasta ? `<span class="producto__nota">Encendido a mano hasta las ${escapeHtml(formatHora(new Date(p.abiertoHasta)))}</span>` : ""}</span>
                <label class="switch">
                  <input type="checkbox" data-producto="${escapeHtml(p.id)}" ${seVende(p) ? "checked" : ""}
                         aria-label="${escapeHtml(p.nombre)}: se puede pedir">
                  <span class="switch__ui" aria-hidden="true"></span>
                  <span class="switch__texto">${textoEstado(p)}</span>
                </label>
              </li>`).join("")}
          </ul>
        </div>`;
    }).join("");
  }

  // Activar o agotar toda una sección. Activar una sección de noche fuera de horario la abre hasta las 03:00.
  qs("[data-lista-productos]").addEventListener("click", async (e) => {
    const volver = e.target.closest("[data-volver-horario]");
    if (volver) {
      volver.disabled = true;
      try {
        pintarProductos(await api(`/panel/categorias/${encodeURIComponent(volver.dataset.volverHorario)}/horario`, { method: "PUT" }));
        aviso("La sección vuelve a su horario normal.", "ok");
      } catch (ex) { volver.disabled = false; aviso(ex.message); }
      return;
    }
    const btn = e.target.closest("[data-seccion-id]");
    if (!btn) return;
    const activar = btn.dataset.disponible === "true";
    const nombre = btn.dataset.seccionNombre;
    if (!activar && !confirm(`¿Marcar como agotados TODOS los productos de «${nombre}»?`)) return;
    btn.disabled = true;
    try {
      const productos = await api(`/panel/categorias/${encodeURIComponent(btn.dataset.seccionId)}/disponible`, {
        method: "PUT", body: { disponible: activar }
      });
      pintarProductos(productos);
      aviso(`${nombre}: ${activar ? "todo disponible" : "todo agotado"}.`, "ok");
    } catch (ex) {
      btn.disabled = false;
      aviso(ex.message);
    }
  });

  qs("[data-lista-productos]").addEventListener("change", async (e) => {
    const input = e.target.closest("[data-producto]");
    if (!input) return;
    input.disabled = true;
    try {
      const p = await api(`/panel/productos/${encodeURIComponent(input.dataset.producto)}/disponible`, {
        method: "PUT", body: { disponible: input.checked }
      });
      aviso(`${p.nombre}: ${seVende(p)
        ? (p.abiertoHasta ? `se puede pedir hasta las ${formatHora(new Date(p.abiertoHasta))}` : "disponible")
        : (p.disponible ? "vuelve a su horario" : "marcado como agotado")}.`, "ok");
      await cargarProductos();   // repinta la lista entera (estado de la sección incluido)
    } catch (ex) {
      input.checked = !input.checked;   // deshacer
      aviso(ex.message);
    } finally { input.disabled = false; }
  });

  // ---------------------------------------------------------------- Servicio online

  async function cargarConfig() {
    try {
      config = await api("/panel/configuracion");
      pintarConfig();
    } catch (e) { aviso(e.message); }
  }

  function pintarConfig() {
    const activo = config.pedidosOnlineActivos;
    const estado = qs("[data-estado-servicio]");
    estado.textContent = activo ? "🟢 Pedidos online: activos" : "🔴 Pedidos online: inactivos";
    estado.dataset.activo = String(activo);

    qs("[data-servicio-texto]").innerHTML = activo
      ? "Servicio de pedidos en línea: <strong>activo</strong>"
      : "Servicio de pedidos en línea: <strong>inactivo</strong>";
    const btn = qs('[data-action="toggle-servicio"]');
    btn.textContent = activo ? "Desactivar pedidos online" : "Activar pedidos online";
    btn.className = "btn btn--lg btn--block " + (activo ? "btn--danger" : "btn--primary");
    btn.hidden = !esAdmin;
    qs("[data-servicio-solo-admin]").hidden = esAdmin;

    qs("#espera").value = config.tiempoEsperaMin;
    pintarResumenNuevo();
    qsa("[data-preset]").forEach((b) => b.setAttribute("aria-pressed", String(Number(b.dataset.preset) === config.tiempoEsperaMin)));
  }

  qs('[data-action="toggle-servicio"]').addEventListener("click", async (e) => {
    const btn = e.currentTarget;   // guardarlo: tras un await, e.currentTarget ya es null
    const activar = !config.pedidosOnlineActivos;
    if (!activar && !confirm("¿Desactivar los pedidos online? Los clientes no podrán pedir hasta que lo vuelvas a activar.")) return;
    btn.disabled = true;
    try {
      config = await api("/panel/configuracion", { method: "PUT", body: { pedidosOnlineActivos: activar } });
      pintarConfig();
      aviso(activar ? "Pedidos online activados." : "Pedidos online desactivados.", "ok");
    } catch (ex) { aviso(ex.message); } finally { btn.disabled = false; }
  });

  qsa("[data-preset]").forEach((b) => b.addEventListener("click", () => { qs("#espera").value = b.dataset.preset; }));

  qs("[data-form-espera]").addEventListener("submit", async (e) => {
    e.preventDefault();
    const minutos = Number(qs("#espera").value);
    if (!Number.isInteger(minutos) || minutos < 5 || minutos > 240) {
      aviso("El tiempo de espera debe estar entre 5 y 240 minutos.");
      return;
    }
    try {
      config = await api("/panel/configuracion", { method: "PUT", body: { tiempoEsperaMin: minutos } });
      pintarConfig();
      aviso(`Tiempo de espera: ${minutos} minutos.`, "ok");
    } catch (ex) { aviso(ex.message); }
  });

  // ---------------------------------------------------------------- Cerrar sesión

  qs('[data-action="logout"]').addEventListener("click", async () => {
    try { await api("/panel/logout", { method: "POST" }); } catch (e) { /* aunque falle, se sale */ }
    mostrarLogin();
  });

  // ---------------------------------------------------------------- Arranque

  (async function arrancar() {
    try {
      const s = await api("/panel/sesion");
      if (s.autenticado) await mostrarApp(s.usuario, s.rol);
      else mostrarLogin();
    } catch (e) {
      mostrarLogin();
      const err = qs("[data-login-error]");
      err.textContent = e.message;
      err.hidden = false;
    }
  })();
})();
