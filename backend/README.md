# Backend - API REST (Java + Spring Boot)

Servicio backend encargado de la lógica de negocio, persistencia relacional en PostgreSQL, validación estricta de datos y capa de seguridad.

---

## 🛠️ Tecnologías

### En uso
| Componente | Para qué se usa en este proyecto |
|---|---|
| **Spring Web (MVC)** | API REST con Tomcat embebido y JSON. También sirve la web (`frontend/`): web, panel y API comparten origen en `http://localhost:8080/`. |
| **Spring Security** | Acceso al panel del personal (sesión con cookie `HttpOnly` + `SameSite=Strict`, protección CSRF), cabeceras de seguridad en todas las respuestas (CSP, `nosniff`, anti-iframe, Referrer-Policy) y límite de peticiones por IP. La API de clientes no usa sesión. |
| **Argon2** (BouncyCastle) | Hash de la contraseña del panel. En la base de datos nunca se guarda la contraseña. |
| **Spring Data JPA (Hibernate)** | Entidades y repositorios sobre PostgreSQL. Consultas parametrizadas (sin inyección SQL) y `@Transactional` para que un pedido (pedido + líneas + pago + ticket) se guarde entero o no se guarde. |
| **Bean Validation** | Validación de los datos del pedido (`@NotBlank`, `@Email`, `@Size`…). Una petición no válida devuelve `400` con el detalle por campo. |
| **Flyway** | Migraciones versionadas del esquema y de la carta (`db/migration/V*.sql`). Hibernate solo valida (`ddl-auto=validate`). |
| **PostgreSQL JDBC** | Conexión a la base de datos (pool HikariCP). Tipos `UUID`, `NUMERIC` (→ `BigDecimal`) y `JSONB`. |
| **Stripe** (`stripe-java`) | Pasarela de pago: página de pago de Stripe (Checkout), cobro en dos pasos (autorizar al pagar, cobrar solo lo que se puede servir) y avisos firmados (webhook). Todo lo de Stripe está en `pago/StripePasarela`; el resto solo conoce la interfaz `pago/PasarelaPago`, así que se puede cambiar a otra pasarela (p. ej. Redsys) escribiendo otra implementación. |

---

## 📋 Requisitos Previos

* **Java JDK:** Versión 17 o 21 (LTS) instalada.
* **PostgreSQL:** Servidor activo en el puerto `5432`.

---

## ⚙️ Configuración del Entorno

1. Acceder a PostgreSQL como superusuario (`psql -U postgres`) y crear un usuario propio para la aplicación y su base de datos:
   ```sql
   CREATE USER pedidos WITH PASSWORD 'elige-una-contraseña';
   CREATE DATABASE app_db OWNER pedidos;
   ```
   La aplicación no usa el superusuario `postgres`: el usuario `pedidos` solo tiene permisos sobre `app_db`.

2. Definir las variables de entorno de conexión (en Windows, abrir una terminal nueva después):
   ```powershell
   setx DB_PASSWORD "la-contraseña-de-pedidos"
   # Opcionales (estos son los valores por defecto):
   # setx DB_URL  "jdbc:postgresql://localhost:5432/app_db"
   # setx DB_USER "pedidos"

   # Cuenta del panel del personal (mínimo 10 caracteres). Se crea al arrancar;
   # si cambias PANEL_PASSWORD y reinicias, se actualiza. Es la ÚNICA cuenta activa:
   # si cambias PANEL_USUARIO, la anterior se desactiva. Sin cuenta activa la web no acepta pedidos.
   setx PANEL_USUARIO "local"
   setx PANEL_PASSWORD "una-contraseña-larga"
   ```

3. Arrancar el backend desde la carpeta `backend/`:
   ```bash
   mvn spring-boot:run
   ```
   Web: http://localhost:8080/ · Panel del personal: http://localhost:8080/panel

   Al arrancar, **Flyway** aplica las migraciones de `src/main/resources/db/migration` (crea las tablas) e Hibernate valida que las entidades JPA coinciden con el esquema (`ddl-auto=validate`). Para cambiar el esquema, añadir un nuevo fichero `V<n>__descripcion.sql`; nunca editar una migración ya aplicada.

---

## 🧪 Tests

Desde la carpeta `backend/`:

```bash
mvn test
```

- Debe terminar en **`BUILD SUCCESS`** (verde). Si sale **`BUILD FAILURE`** (rojo), algo se ha roto: el resumen final indica qué test falló y por qué. Ejecútalo antes de cada commit.
- No necesita la base de datos de desarrollo ni Docker: los tests arrancan una **PostgreSQL 17 embebida** temporal (la primera vez Maven descarga sus binarios, tarda un poco más). No tocan `app_db`.

Qué se prueba (223 tests; la pasarela de pago es una **simulada** — `support/PasarelaDePrueba` —, así que no hace falta Stripe ni internet):
| Fichero | Qué comprueba |
|---|---|
| `service/HorarioServiceTest` | Franja de noche: 19:59 no, 20:00 sí, medianoche, franjas que cruzan la medianoche, hora de España en verano e invierno, franja no válida. Jornada de 03:00 a 03:00 y semana de trabajo. |
| `service/InformeSemanalTest` | CSV del lunes (ventas sin datos personales), vaciado de pedidos/pagos/líneas/tickets, la semana en curso no se toca, la numeración no se reinicia. |
| `web/CuentaYSesionPanelTest` | Una sola cuenta activa, sin cuenta no hay pedidos, la sesión se cierra si la cuenta se desactiva, cambio de id de sesión y de token CSRF al entrar, escrituras sin sesión, CORS del panel, `/` y `/panel`. |
| `web/PedidoRobustezTest` | Líneas nulas, 51 líneas, textos largos, caracteres de control, cuerpo > 10 000 bytes (413), doble clic simultáneo, fecha del pago, cambios de configuración simultáneos. |
| `config/LimiteTamanoFilterTest` | Tamaño máximo del cuerpo con y sin `Content-Length`; límite propio de los avisos de la pasarela. |
| `web/PedidoApiTest` | Pedido pagado (justificante, importes del servidor, pago y ticket guardados), sin duplicados, agotados y fuera de horario, validaciones y CORS. |
| `web/PagoPasarelaTest` | Pago con la pasarela: iniciar no guarda nada, pendiente (202), abandonado (410), cobro parcial si algo se agota / falta un componente / acaba la noche mientras se paga, todo agotado o local cerrado (se libera la retención), precio autorizado, fallo al cobrar, Bizum, avisos firmados (válido, repetido, firma falsa), misma clave con otra cesta (409), tiempo límite para pagar. |
| `pago/StripePasarelaTest` | Firma de los avisos de Stripe (HMAC-SHA256 como lo hace Stripe): válida, otro secreto, cuerpo manipulado, aviso antiguo, sin firma; configuración de métodos de pago. |
| `service/DatosCobroTest` | El pedido viaja en los metadatos del cobro y vuelve igual (reparto en varias claves de 500 caracteres). |
| `service/CaducadorPagosTest` | Cierre programado de los cobros al acabar el tiempo y caducidad de respaldo en la pasarela. |
| `service/OrdenProductosTest`, `web/OrdenProductosApiTest` | Orden alfabético de los productos (sin tildes ni mayúsculas, ignorando «½») en el catálogo y en el panel. |
| `web/VentasTest` | Estadísticas: cierre de jornada (solo lo cobrado, sin duplicar), el informe semanal no las borra, vistas diaria/semanal/mensual/anual, ir hacia atrás, detalle de un periodo, seguridad. |
| `web/PedidoDesdePanelTest` | Registrar pedidos por teléfono o en el local (pendientes de pago, agotados permitidos, validación, sesión y CSRF), cobrar en efectivo o tarjeta al entregar (una sola vez) e informe semanal con lo cobrado y lo no recogido. |
| `web/CartaApiTest` | Catálogo completo, packs, disponibilidad de día y de noche, agotados. |
| `web/PanelApiTest` | Acceso al panel (401 sin sesión, contraseña errónea, hash Argon2, CSRF, cerrar sesión), pedidos de la jornada (hasta las 03:00), marcar entregado (dos veces o a la vez → 409), productos agotados, servicio activo/inactivo y tiempo de espera. |
| `web/SeguridadYAlergenosTest` | Cabeceras de seguridad y alérgenos (opcionales) de cada producto. |
| `config/LimitePeticionesFilterTest` | Límite por IP y minuto, rutas codificadas (`/api/%70agos`), consultas de pago, limpieza de memoria. |

### Tests de funciones pendientes

```bash
mvn test -Ppendientes
```

Ejecuta solo los tests marcados con `@Tag("pendiente")`: describen funciones de la hoja de ruta que aún no están hechas y **fallan a propósito** (por eso `mvn test` no los ejecuta). **Ahora mismo no hay ninguno**: los dos que había (pasarela de pago real e idempotencia estricta) ya pasan y están en `web/PagoPasarelaTest`.

---

## 🔌 API

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/carta` | Carta completa (categorías, productos, extras) con precios y disponibilidad **de este momento**. Es la única fuente de la carta para la web. |
| `POST` | `/api/pagos` | Empieza el pago: crea el cobro en Stripe y devuelve la página de pago (`urlPago`). **No guarda nada.** |
| `GET` | `/api/pagos/{sesion}` | Al volver de Stripe: `200` justificante (registra el pedido si está pagado) · `202` aún pendiente · `410` no se ha cobrado nada. |
| `POST` | `/api/pagos/stripe/aviso` | Aviso firmado de Stripe (webhook) cuando el cliente paga: registra el pedido aunque el cliente no vuelva a la web. |

### Panel del personal (`/api/panel/**`, requiere sesión)
| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/panel/sesion` | ¿Hay sesión? Entrega además el token CSRF (cookie `XSRF-TOKEN`). |
| `POST` | `/api/panel/login` | `{usuario, password}` → inicia sesión (`401` si no coinciden). Limitado a 5 intentos/minuto por IP. |
| `POST` | `/api/panel/logout` | Cierra la sesión. |
| `GET` | `/api/panel/pedidos/hoy` | Pedidos de hoy (hora de España) con código, cliente, teléfono y líneas. |
| `POST` | `/api/panel/pedidos` | Registra un pedido **por teléfono o en el local**: `{origen: TELEFONO\|LOCAL, nombre, telefono?, lineas}`. Queda `PENDIENTE_PAGO` (se cobra al recogerlo). Admite productos agotados o fuera de horario. `201`. |
| `POST` | `/api/panel/pedidos/{numero}/entregar` | Marca el pedido como `ENTREGADO`. Los pendientes de pago se cobran a la vez: cuerpo `{metodoPago: EFECTIVO\|TARJETA_LOCAL}` (obligatorio para ellos, `422` si falta). Si ya estaba entregado → `409` con la hora de entrega. |
| `GET` / `PUT` | `/api/panel/productos` · `/api/panel/productos/{id}/disponible` | Ver productos / marcar disponible o agotado. |
| `PUT` | `/api/panel/categorias/{id}/disponible` | Activar o agotar toda una sección (`{disponible: true/false}`). Activar una sección de noche fuera de horario la abre hasta el final de la jornada (03:00). |
| `PUT` | `/api/panel/categorias/{id}/horario` | Una sección abierta a mano vuelve a su horario normal. |
| `GET` / `PUT` | `/api/panel/ingredientes` · `/api/panel/ingredientes/{id}/disponible` | Ver ingredientes (con los productos que los llevan) / marcar uno como agotado: todo lo que lo lleva deja de poder pedirse (`FALTA_INGREDIENTE`). |
| `GET` | `/api/panel/ventas?vista=DIARIA\|SEMANAL\|MENSUAL\|ANUAL&atras=0` | Gráfico de ventas: barras (cada una con su periodo `desde`–`hasta` y `total`) y cifras (total, media, mejor periodo). `atras` = pantallas hacia atrás. |
| `GET` | `/api/panel/ventas/detalle?desde=AAAA-MM-DD&hasta=AAAA-MM-DD` | Dinero vendido en el periodo y unidades de cada producto. |
| `GET` / `PUT` | `/api/panel/configuracion` | Pedidos online activos/inactivos y tiempo medio de espera (5–240 min, por defecto 45). |

Las peticiones que cambian datos llevan la cabecera `X-XSRF-TOKEN` con el valor de la cookie `XSRF-TOKEN`.

### Disponibilidad y horario
Un producto no se puede pedir si:
- `AGOTADO`: no existe, tiene `disponible = false` o su sección tiene `activa = false`.
- `FALTA_INGREDIENTE`: lleva un ingrediente agotado desde el panel.
- `FUERA_DE_HORARIO`: su categoría tiene franja de mañana o de tarde (`categorias.franja` = `MANANA` / `TARDE`, migración V15) y ahora está fuera de ella. Por defecto, todos los días de 08:00 a 14:00 y de 16:00 a 20:00 (`HORARIO_MANANA_DESDE/HASTA`, `HORARIO_TARDE_DESDE/HASTA`).
- `SOLO_NOCHE`: su categoría tiene `solo_noche = true` (en el ejemplo, «Productos de finde noche») y la hora actual en España está fuera de la franja de noche. La franja se configura con `HORARIO_NOCHE_DESDE` (por defecto `20:00`) y `HORARIO_NOCHE_HASTA` (por defecto `03:00` del día siguiente: si es menor que "desde", la franja cruza la medianoche); días con `HORARIO_NOCHE_DIAS` (por defecto viernes a domingo).

### Pago: `POST /api/pagos` → página de Stripe → `GET /api/pagos/{sesion}`
Cabecera obligatoria `Idempotency-Key: <UUID>` (un UUID por intento de pago; se pasa a Stripe): repetir la petición con la misma clave y la misma cesta devuelve el mismo cobro; con otra cesta → `409`.

Cuerpo (nunca se envían datos de tarjeta ni precios; los importes se calculan en el servidor con los precios de la base de datos):
```json
{
  "nombre": "María García",
  "email": "maria@ejemplo.com",
  "telefono": "600 000 000",
  "lineas": [ { "productoId": 2, "cantidad": 1 }, { "productoId": 61, "cantidad": 2 } ]
}
```
Respuesta `201`: `{ "sesionId": "cs_test_…", "urlPago": "https://checkout.stripe.com/…", "total": 18.00, "productosNoIncluidos": [] }`. Errores: `400` datos o cabecera no válidos (detalle en `campos`) · `409` clave ya usada con otra cesta · `413` más de 10 000 bytes · `422` nada que se pueda pedir · `502` Stripe no responde · `503` pedidos desactivados, sin cuenta del panel o sin `STRIPE_SECRET_KEY`.

Cómo funciona (cobro en dos pasos):
1. `POST /api/pagos` comprueba qué se puede pedir y crea la sesión de Stripe Checkout. En la base de datos **no se guarda nada**: el pedido viaja en los metadatos del cobro.
2. El cliente paga en la página de Stripe. Con **tarjeta** (y Apple Pay / Google Pay) el importe solo queda **autorizado** (retenido). Los métodos sin cobro en dos pasos (**Bizum**) se cobran al momento.
3. Stripe devuelve al cliente a `/?pago=<sesión>#/pago` y la web pregunta `GET /api/pagos/{sesión}`; además Stripe envía su aviso firmado a `/api/pagos/stripe/aviso`. Lo que llegue antes **confirma** el pago: vuelve a comprobar disponibilidad, horario y servicio, guarda pedido + líneas + pago + ticket en una transacción y **cobra solo lo que se puede servir** (lo demás se libera sin cobrarse y sale en `productosNoIncluidos`). Si no queda nada, **cancela la autorización** (`410`, no se cobra nada).
4. Un cobro crea como mucho un pedido (bloqueo por cobro + `pedidos.referencia_pago` único): el aviso y el regreso del cliente a la vez no duplican nada ni cobran dos veces.
5. **Tiempo límite para pagar** (`TIEMPO_PAGO_MINUTOS`, por defecto 5): al acabar, el servidor cierra el cobro en Stripe y ya no se puede pagar. Respaldo: Stripe lo caduca a los ~31 min (su mínimo) y un pago con tarjeta hecho fuera de tiempo se cancela sin cobrar.

Orígenes CORS permitidos: variable `CORS_ORIGINS` (por defecto `http://localhost:5500,http://127.0.0.1:5500`).

---

## 🚀 Variables de entorno

Todo se configura con variables de entorno. La publicación de la demo (GitHub Pages + Render + Supabase) está explicada paso a paso en [`DESPLIEGUE.md`](../DESPLIEGUE.md).

| Variable | Para qué | Por defecto |
|---|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Conexión a PostgreSQL | local / `pedidos` / — |
| `PANEL_USUARIO`, `PANEL_PASSWORD` | Cuenta de administrador del panel (contraseña ≥ 10 caracteres) | — (sin cuenta) |
| `PANEL_SEMIADMIN_USUARIO`, `PANEL_SEMIADMIN_PASSWORD` | Cuenta opcional de semi-administrador: todo menos marcar pedidos como entregados y encender/apagar los pedidos online (el servidor responde 403) | — (sin cuenta) |
| `STRIPE_SECRET_KEY` | Clave secreta de Stripe: `sk_test_…` (pruebas, no mueve dinero) o `sk_live_…` (real). **Sin ella no se aceptan pedidos.** | — |
| `STRIPE_WEBHOOK_SECRET` | Secreto `whsec_…` para comprobar la firma de los avisos de Stripe (en local lo da `stripe listen`; en producción, el del webhook creado en el panel de Stripe) | — |
| `STRIPE_METODOS_PAGO` | Métodos que se ofrecen (`card` incluye Apple Pay y Google Pay). Con Bizum activado en Stripe: `card,bizum` | `card` |
| `URL_PUBLICA` | Dirección pública de la web a la que vuelve el cliente tras pagar (p. ej. `https://usuario.github.io/sr-pedidos`). Obligatoria y con `https://` si la clave es `sk_live_` | la de la petición |
| `PORT` | Puerto del servidor (lo fijan plataformas como Render) | `8080` |
| `SERVER_FORWARD_HEADERS_STRATEGY` | `native` detrás de un proxy (Render): el límite por IP ve la IP real del cliente | — |
| `VENTAS_CIERRE_ACTIVO`, `VENTAS_CIERRE_CRON` | Guardar cada noche el resumen de ventas de las jornadas cerradas (gráfico del panel) | `true`, `0 10 3 * * *` (03:10) |
| `TIEMPO_PAGO_MINUTOS` | Minutos que tiene el cliente para pagar (1–60). Después el pago se cierra sin cobrar | `5` |
| `SESION_COOKIE_SEGURA` | `true` en producción (con HTTPS): la cookie de sesión solo viaja cifrada | `false` |
| `FRONTEND_DIR` | Carpeta de la web | `file:../frontend/` |
| `FRONTEND_CACHE_SEGUNDOS` | Caché de la web en el navegador (p. ej. `3600` en producción) | `0` |
| `CORS_ORIGINS` | Solo si la web se sirve desde otro dominio | `localhost:5500` |
| `LIMITE_PEDIDOS_MINUTO`, `LIMITE_LOGIN_MINUTO`, `LIMITE_CONSULTAS_PAGO_MINUTO` | Límite de peticiones por IP (iniciar pagos, acceso al panel, comprobar un pago al volver) | `10`, `5`, `120` |
| `LIMITE_CUERPO_BYTES` | Tamaño máximo del cuerpo de las peticiones a la API (si no, 413) | `10000` |
| `HORARIO_FIN_JORNADA` | Hora a la que termina la jornada ("pedidos de hoy" e informe semanal) | `03:00` |
| `INFORME_SEMANAL_ACTIVO`, `INFORME_SEMANAL_CRON`, `INFORMES_DIR` | Informe semanal y vaciado de pedidos (lunes 04:00) y carpeta donde se guarda | `true`, `0 0 4 * * MON`, `../informes` |
| `HORARIO_MANANA_DESDE`, `HORARIO_MANANA_HASTA`, `HORARIO_TARDE_DESDE`, `HORARIO_TARDE_HASTA` | Franjas de mañana y de tarde (todos los días, sin cruzar la medianoche) | `08:00`, `14:00`, `16:00`, `20:00` |
| `HORARIO_NOCHE_DIAS`, `HORARIO_NOCHE_DESDE`, `HORARIO_NOCHE_HASTA` | Días y franja de las secciones de noche (la franja cuenta como del día en que empieza) | `FRIDAY,SATURDAY,SUNDAY`, `20:00`, `03:00` |

Para un negocio real habría que añadir además: dominio propio, copias de seguridad diarias de la base de datos, una cuenta de Stripe en modo real (claves `sk_live_…`, webhook registrado en el panel de Stripe a `https://<dominio>/api/pagos/stripe/aviso` con los eventos `checkout.session.completed` y `checkout.session.async_payment_succeeded`) y los datos legales del titular.
