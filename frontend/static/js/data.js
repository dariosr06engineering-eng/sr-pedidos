/**
 * data.js — Datos fijos de la web (nombre, avisos y opciones).
 * La CARTA (categorías, productos, precios, extras) no está aquí: viene del backend
 * (GET /api/carta), que es la única fuente.
 */
window.App = window.App || {};

App.data = {
  local: {
    nombre: "Pedidos SR"
  },

  /**
   * Alérgenos (OPCIONAL): solo tienen sentido si se venden alimentos. El backend siempre los
   * envía (columna productos.alergenos, migración V5); con true, la carta y el pedido los muestran.
   */
  mostrarAlergenos: false,

  avisos: [
    "Solo recogida en el local: no se hacen envíos a domicilio.",
    "Proyecto de demostración: el catálogo es de ejemplo y los pagos usan el modo de prueba de Stripe."
  ]
};
