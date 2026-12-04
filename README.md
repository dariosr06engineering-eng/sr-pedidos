# Pedidos SR

Web de **pedidos online para recoger en el local** (*click & collect*), válida para cualquier tipo de negocio: el
cliente elige en el catálogo, paga con Stripe y recibe un justificante con su número de pedido y un código de
recogida; el personal ve el pedido al momento en su panel.

> **Proyecto de demostración.** No es un negocio real: el catálogo («Sección 1», «Producto 1»…) es de ejemplo y los pagos usan el **modo de prueba de
> Stripe** (no se mueve dinero).

- **Web**: https://dariosr06engineering-eng.github.io/sr-pedidos/
- **API y panel del personal**: alojados en Render (plan gratuito: si nadie la ha usado en un rato, la primera carga
  tarda hasta un minuto mientras el servidor se despierta).

## Qué hace

| Cliente | Local (panel de gestión, con cuenta de administrador y otra opcional de semi-administrador) |
|---|---|
| Catálogo con disponibilidad en tiempo real (agotados, secciones de mañana, tarde o noche, componentes que faltan) | Pedidos de la jornada con su código de recogida; «Marcar entregado» |
| Cesta y pago en la página de Stripe | Registrar pedidos por teléfono o en el mostrador (se cobran al entregarlos) |
| Justificante con nº de pedido, fecha y hora, código de 4 dígitos y hora estimada de recogida | Agotar o activar productos, secciones enteras o componentes |
| Enlace «Mi pedido» para volver a ver el pedido si se cierra la página | Activar o pausar los pedidos online y fijar el tiempo de espera |
| | Estadísticas de ventas (diarias, semanales, mensuales y anuales) en un gráfico SVG propio |

### Detalles técnicos que merecen la pena

- **Cobro en dos pasos** (Stripe Checkout con `capture_method=manual`): al pagar solo se retiene el importe; al
  confirmar, el servidor vuelve a comprobar la disponibilidad y **cobra solo lo que se puede servir**. Si no queda nada,
  cancela la retención.
- **Un pago nunca crea dos pedidos**: clave de idempotencia por intento, `UNIQUE` en la referencia del cobro, bloqueo
  `pg_advisory_xact_lock` por cobro y una tabla de cobros ya procesados que sobrevive al borrado semanal.
- **Importes calculados en el servidor**: el navegador solo envía `productoId` y `cantidad`.
- **Seguridad**: CSP estricta (sin scripts ni estilos en línea), sesión del panel `HttpOnly` + `SameSite=Strict` con
  CSRF, contraseñas con Argon2, límite de peticiones por IP, límite de tamaño de las peticiones, validación de
  caracteres invisibles Unicode y seguridad por filas (RLS) en la base de datos.
- **Privacidad**: los datos personales de los pedidos se borran cada semana; solo quedan estadísticas sin datos personales.
- **249 tests** de integración (MockMvc + PostgreSQL embebido) con una pasarela de pago simulada: no necesitan
  internet ni Stripe.

## Tecnologías

- **Backend**: Java 17 · Spring Boot 4 (Spring Security 7, Hibernate 7) · PostgreSQL 17 · Flyway · Stripe Java SDK · Maven
- **Frontend**: HTML, CSS y JavaScript sin frameworks ni paso de compilación (SPA con rutas por `#`)
- **Infraestructura**: Docker (desarrollo) · GitHub Pages (web) · Render (API) · Supabase (base de datos) · GitHub Actions

```
GitHub Pages ── web del cliente (estática) ──► Render: API Spring Boot + panel ──► Supabase (PostgreSQL)
                                                     │
                                                     └──► Stripe (modo de prueba)
```

## Estructura

```
backend/    API REST en Spring Boot (código en src/main/java, migraciones en src/main/resources/db/migration, tests en src/test)
frontend/   templates/index.html (web del cliente) · panel/index.html (panel) · static/ (CSS, JS, tipografía)
.github/    flujo que publica la web en GitHub Pages
render.yaml Blueprint del servicio de Render
Dockerfile, docker-compose.yml   imagen del backend y entorno de desarrollo
```

Más detalle de la API y de todas las variables de entorno en [`backend/README.md`](backend/README.md).

## Ejecutarlo en local

### Con Docker (lo más sencillo)

1. Instala Docker Desktop y ábrelo.
2. Copia `.env.example` como `.env` y rellena los valores (contraseña de la base de datos inventada, usuario y contraseña
   del panel, y tu clave de Stripe de prueba `sk_test_…`).
3. Desde la carpeta del proyecto:

   ```powershell
   docker compose up --build -d
   ```

4. Web: http://localhost:8080/ · Panel: http://localhost:8080/panel

### Sin Docker

Necesitas Java 17, Maven y PostgreSQL 17 con una base de datos `app_db` cuyo dueño sea el usuario `pedidos`
(comandos en `backend/README.md`). Después, con las variables `DB_PASSWORD`, `PANEL_USUARIO`, `PANEL_PASSWORD` y
`STRIPE_SECRET_KEY` definidas:

```powershell
cd backend
mvn spring-boot:run
```

### Tests

```powershell
cd backend
mvn test
```

## Opcional: negocios de comida (alérgenos)

El backend guarda los **14 alérgenos** de declaración obligatoria de la UE por producto (columna
`productos.alergenos`, migración `V5`) y la API los devuelve siempre. La web **no los muestra** porque el catálogo de
ejemplo no es de comida. Para activarlos:

1. En `frontend/static/js/data.js`, pon `mostrarAlergenos: true` (el catálogo y el pedido los enseñan, con un aviso
   mientras no estén confirmados).
2. Rellénalos en una migración nueva, por ejemplo
   `UPDATE productos SET alergenos = '["GLUTEN", "HUEVO"]', alergenos_confirmados = TRUE WHERE id = 30;`

## Publicarlo

Paso a paso (Supabase, Render, Stripe y GitHub Pages) en [`DESPLIEGUE.md`](DESPLIEGUE.md).
