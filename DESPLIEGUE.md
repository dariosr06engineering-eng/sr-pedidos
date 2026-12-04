# Publicar Pedidos SR (GitHub Pages + Render + Supabase)

Cómo queda montado:

| Pieza | Dónde | Coste |
|---|---|---|
| Web del cliente (HTML, CSS, JS) | **GitHub Pages** | Gratis |
| API en Java + panel del personal | **Render** (servicio web con Docker) | Gratis (se duerme tras 15 min sin uso) |
| Base de datos PostgreSQL | **Supabase** | Gratis (se pausa tras 7 días sin uso) |
| Pagos | **Stripe en modo de prueba** | Gratis (no se mueve dinero) |

GitHub Pages solo puede servir archivos estáticos, por eso la parte en Java va en Render.

Hazlo **en este orden**: cada paso necesita un dato del anterior. En los ejemplos, el usuario de GitHub es
`dariosr06engineering-eng` y el repositorio `sr-pedidos`, así que la web quedará en
`https://dariosr06engineering-eng.github.io/sr-pedidos/`.

---

## 1. Supabase: la base de datos

1. Entra en https://supabase.com → **Start your project** → inicia sesión con GitHub.
2. **New project**:
   - *Name*: `sr-pedidos`
   - *Database Password*: pulsa **Generate a password** y **guárdala** (la necesitarás en el paso 3).
   - *Region*: **Central EU (Frankfurt)** (la misma zona que Render, así va más rápido).
   - Plan **Free** → **Create new project**. Tarda un par de minutos.
3. Arriba, pulsa **Connect** → pestaña **Connection String** → tipo **JDBC** → en *Method* elige **Session pooler**.
   Verás algo como:

   ```
   jdbc:postgresql://aws-0-eu-central-1.pooler.supabase.com:5432/postgres?user=postgres.abcdefghijkl&password=[YOUR-PASSWORD]
   ```

   De ahí salen tres valores (apúntalos):

   | Variable | Valor (ejemplo) |
   |---|---|
   | `DB_URL` | `jdbc:postgresql://aws-0-eu-central-1.pooler.supabase.com:5432/postgres?sslmode=require` |
   | `DB_USER` | `postgres.abcdefghijkl` (lo que va después de `user=`) |
   | `DB_PASSWORD` | la contraseña del paso 2 |

   > **Por qué «Session pooler»**: la conexión directa de Supabase solo funciona por IPv6 y Render no la admite.
   > El *session pooler* funciona por IPv4 y admite todo lo que usa la aplicación.

4. No hace falta crear tablas: la aplicación las crea sola al arrancar (migraciones de Flyway).
5. (Recomendado) **Project Settings → Data API** → desactívala. La aplicación no la usa. Aun así, la migración
   `V14` activa la seguridad por filas (RLS) en todas las tablas, así que esa API no puede leer los pedidos.

---

## 2. Stripe: la clave de prueba

1. Entra en https://dashboard.stripe.com y asegúrate de que arriba a la derecha está activado **Modo de prueba**
   (*Test mode*).
2. **Desarrolladores → Claves de API** → copia la **Clave secreta**, que empieza por `sk_test_…`.
   Es tu `STRIPE_SECRET_KEY`. **Nunca** uses aquí una clave `sk_live_…`.

El webhook (avisos de Stripe) se configura en el paso 4, cuando ya exista la dirección de Render.

---

## 3. Render: la API y el panel

1. Entra en https://render.com → **Get Started** → inicia sesión con GitHub y da acceso al repositorio `sr-pedidos`.
2. **New → Blueprint** → elige el repositorio `sr-pedidos` → Render lee `render.yaml` y propone el servicio
   `sr-pedidos`.
3. Te pedirá los valores marcados como secretos. Rellénalos así:

   | Variable | Valor |
   |---|---|
   | `DB_URL`, `DB_USER`, `DB_PASSWORD` | los del paso 1 |
   | `PANEL_USUARIO` | el usuario que quieras para el panel (p. ej. `local`) |
   | `PANEL_PASSWORD` | una contraseña de **al menos 10 caracteres** (si no, no hay cuenta y la web no acepta pedidos) |
   | `PANEL_SEMIADMIN_USUARIO`, `PANEL_SEMIADMIN_PASSWORD` | opcional: una segunda cuenta, de semi-administrador (puede todo menos entregar pedidos y encender o apagar los pedidos online). Si no la quieres, déjalas vacías |
   | `STRIPE_SECRET_KEY` | la `sk_test_…` del paso 2 |
   | `STRIPE_WEBHOOK_SECRET` | de momento déjalo vacío (paso 4) |
   | `URL_PUBLICA` | `https://dariosr06engineering-eng.github.io/sr-pedidos` (sin `/` al final) |
   | `CORS_ORIGINS` | `https://dariosr06engineering-eng.github.io` (solo el dominio, sin `/sr-pedidos`) |

4. **Apply**. La primera vez tarda unos minutos (compila Java con Docker). Cuando ponga **Live**, la dirección del
   servicio aparece arriba, por ejemplo `https://sr-pedidos.onrender.com` (si el nombre ya estaba cogido, Render le
   añade unas letras: usa la que te dé).
5. Comprueba que funciona abriendo en el navegador:
   - `https://sr-pedidos.onrender.com/api/carta` → debe salir el catálogo en JSON.
   - `https://sr-pedidos.onrender.com/panel` → el acceso al panel del personal.

> En el plan gratuito, si nadie usa el servicio durante 15 minutos, Render lo duerme. La siguiente visita tarda
> hasta un minuto en cargar el catálogo: la web lo avisa con «Cargando el catálogo…».

---

## 4. Stripe: el webhook (recomendado)

Sin webhook la web funciona igual (confirma el pago al volver de Stripe), pero si el cliente cierra la pestaña justo
después de pagar, el pedido solo se registra con el aviso de Stripe.

1. Stripe (en **modo de prueba**) → **Desarrolladores → Webhooks → Añadir destino / endpoint**.
2. URL: `https://sr-pedidos.onrender.com/api/pagos/stripe/aviso` (con tu dirección de Render).
3. Eventos: `checkout.session.completed` y `checkout.session.async_payment_succeeded`.
4. Guarda y copia el **secreto de firma** (`whsec_…`).
5. Render → servicio `sr-pedidos` → **Environment** → `STRIPE_WEBHOOK_SECRET` = ese valor → **Save changes**
   (Render reinicia el servicio solo).

---

## 5. GitHub Pages: la web

1. En GitHub, repositorio `sr-pedidos` → **Settings → Pages** → *Source*: **GitHub Actions**.
2. **Settings → Secrets and variables → Actions → pestaña Variables → New repository variable**:
   - *Name*: `API_URL`
   - *Value*: `https://sr-pedidos.onrender.com` (tu dirección de Render, sin `/api` ni `/` al final)
3. **Actions → «Publicar la web en GitHub Pages» → Run workflow**. En un minuto la web está en
   `https://dariosr06engineering-eng.github.io/sr-pedidos/`.

A partir de ahora, cada `git push` a `main` que cambie algo en `frontend/` vuelve a publicar la web sola, y cada
push a `main` vuelve a desplegar la API en Render.

---

## 6. Prueba completa

1. Abre la web → **Hacer un pedido** → añade algo → **Tramitar pedido** → datos inventados → **Ir a pagar**.
2. Paga en la página de Stripe (en modo de prueba no se cobra nada).
3. Debes volver a la web con el justificante y el enlace «Mi pedido».
4. En `https://sr-pedidos.onrender.com/panel` (con `PANEL_USUARIO` y `PANEL_PASSWORD`) aparece el pedido.

## Si algo falla

| Síntoma | Causa probable |
|---|---|
| La web dice «No se ha podido cargar el catálogo» | `API_URL` mal escrita en GitHub, o `CORS_ORIGINS` en Render no es exactamente `https://<usuario>.github.io` |
| Render no arranca y en *Logs* sale un error de conexión a la base de datos | `DB_URL`/`DB_USER`/`DB_PASSWORD` mal copiados, o no usaste el *Session pooler* |
| «Ahora mismo no se aceptan pedidos» / error 503 al pagar | Falta `STRIPE_SECRET_KEY` o `PANEL_PASSWORD` tiene menos de 10 caracteres |
| Tras pagar vuelve a una dirección rara | `URL_PUBLICA` no coincide con la dirección de GitHub Pages |
| Supabase dice que el proyecto está en pausa | Lleva 7 días sin uso: en su panel, **Restore project** |
