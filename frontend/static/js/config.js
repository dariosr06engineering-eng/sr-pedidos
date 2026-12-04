/**
 * config.js — Dirección de la API cuando la web se publica en OTRO dominio que el backend.
 *
 * Normalmente se deja así (sin definir): la web usa la API del mismo origen ("/api"), que es lo
 * que pasa cuando el propio backend sirve la web (http://localhost:8080/ o el servidor de Render).
 *
 * En GitHub Pages este archivo lo reescribe el flujo de publicación
 * (.github/workflows/pages.yml) con la variable del repositorio API_URL, por ejemplo:
 *   window.APP_API_BASE = "https://sr-pedidos.onrender.com/api";
 */
