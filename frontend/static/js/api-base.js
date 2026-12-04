/**
 * api-base.js — Base común para hablar con el backend (web del cliente y panel del personal).
 *
 * - BASE: lo normal es que el propio backend sirva la web → la API está en el mismo origen
 *   ("/api"). Si la web se abre con el servidor de desarrollo de Python (puerto 5500), apunta
 *   al 8080. Se puede forzar con window.APP_API_BASE (config.js),
 *   p. ej. cuando la web está en GitHub Pages y la API en otro dominio.
 * - peticion(): hace el fetch, lee el JSON y convierte los errores en ApiError con el mensaje
 *   del servidor (`detail`) y, si los hay, los campos no válidos (`campos`).
 */
window.App = window.App || {};

App.http = (function () {
  const BASE = window.APP_API_BASE
    || (location.port === "5500" ? `${location.protocol}//${location.hostname}:8080/api` : "/api");

  class ApiError extends Error {
    constructor(mensaje, status, campos, datos) {
      super(mensaje);
      this.status = status;
      this.campos = campos || null;
      /** Respuesta de error completa del servidor (p. ej. `motivo`), o null. */
      this.datos = datos || null;
    }
  }

  const SIN_CONEXION = "No se ha podido conectar con el servidor. Comprueba tu conexión e inténtalo de nuevo.";

  /**
   * @param {string} ruta  p. ej. "/carta"
   * @param {object} opciones  method, headers, body (objeto → JSON), credentials, cache, sinConexion (mensaje)
   */
  async function peticion(ruta, { method = "GET", headers = {}, body, credentials, cache, sinConexion = SIN_CONEXION } = {}) {
    const cabeceras = { ...headers };
    if (body !== undefined) cabeceras["Content-Type"] = "application/json";
    let res;
    try {
      res = await fetch(BASE + ruta, {
        method, credentials, cache, headers: cabeceras,
        body: body === undefined ? undefined : JSON.stringify(body)
      });
    } catch (e) {
      throw new ApiError(sinConexion, 0);
    }
    const datos = await res.json().catch(() => null);
    if (!res.ok) {
      const detalle = datos && datos.detail ? datos.detail : "No se ha podido completar la operación.";
      throw new ApiError(detalle, res.status, datos && datos.campos, datos);
    }
    return datos;
  }

  return { BASE, peticion, ApiError };
})();
