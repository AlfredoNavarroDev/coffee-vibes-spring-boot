# Desplegar Coffee Vibes (Neon, Render y Vercel)

Todo en planes gratuitos. Los secretos se escriben en los paneles, nunca en el repositorio.

Render despliega la rama `main` (`render.yaml`), así que estos cambios tienen que estar en ella antes de empezar.

## 1. Neon

1. Crear un proyecto nuevo en la región AWS US East (N. Virginia), con la base vacía.
2. Copiar la cadena de **conexión directa** (host sin `-pooler`) y separarla:
   - `DB_URL=jdbc:postgresql://<host>/<base>?sslmode=require`
   - `DB_USER`, `DB_PASSWORD`

## 2. Mercado Pago (modo prueba)

Seguir [Desarrollo local, Mercado Pago](desarrollo-local.md#mercado-pago): vendedor y comprador de prueba. `MP_ACCESS_TOKEN` es el token del **vendedor de prueba**.

## 3. Render

1. New > Blueprint, elegir este repositorio. Render lee `render.yaml`.
2. Completar las variables que pide:

| Variable | Valor |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Los de Neon |
| `MP_ACCESS_TOKEN` | Token del vendedor de prueba |
| `MP_WEBHOOK_SECRET` | Vacío por ahora (si el formulario no lo admite, un valor aleatorio); se completa en el paso 5 |
| `GOOGLE_CLIENT_ID` | El ID de cliente de OAuth |
| `CORS_ORIGIN`, `FRONTEND_URL` | La URL de Vercel; hasta el paso 4, `https://example.com` como valor provisional |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `ADMIN_NAME` | El primer administrador, con una contraseña nueva |

   - `CORS_ORIGIN` y `FRONTEND_URL` hacen falta para que el sitio funcione (sin ellas el backend arranca con valores de `localhost`) y van **sin barra final**: CORS compara el origen de forma exacta, y a `FRONTEND_URL` se le añade la ruta de vuelta del pago. Nunca usar `*` en `CORS_ORIGIN`, porque se admiten credenciales.
   - `ADMIN_EMAIL` y `ADMIN_PASSWORD` se definen o se quitan juntas: con una sola, el backend no arranca. La contraseña debe tener 8 caracteres o más; no reutilizar la antigua contraseña de prueba de los datos locales (el backend no lo impide). Un email cuyo dominio no lleva punto detiene el arranque. Si el email ya es de un cliente, no se crea el administrador: solo queda un aviso en el log.

3. Comprobar `https://<servicio>.onrender.com/api/health` y `/api/api-docs`.

## 4. Vercel

1. Add New > Project, este repositorio, **Root Directory** `app/frontend`, Node.js 22.
2. Variables:
   - `NEXT_PUBLIC_API_URL=https://<servicio>.onrender.com/api`
   - `NEXT_PUBLIC_GOOGLE_CLIENT_ID=<id de cliente>`
   - `NEXT_PUBLIC_SITE_URL=https://<proyecto>.vercel.app`
3. Desplegar. Si el dominio de producción difiere de `NEXT_PUBLIC_SITE_URL`, corregir la variable y volver a desplegar.
4. Poner el dominio de producción (con `https://` y sin barra final) en `CORS_ORIGIN` y `FRONTEND_URL` de Render, y elegir guardar y desplegar: el backend lee las variables solo al arrancar.

Las variables `NEXT_PUBLIC_*` quedan fijadas al construir: si cambian, hay que volver a desplegar.

## 5. Webhook y Google

1. En la aplicación del vendedor de prueba, "Webhooks", modo productivo, evento "Pagos", URL `https://<servicio>.onrender.com/api/payments/webhook`. Copiar la clave secreta a `MP_WEBHOOK_SECRET` en Render y elegir guardar y desplegar.
2. En Google Cloud Console, añadir la URL de Vercel a "Orígenes autorizados de JavaScript". Para crear el cliente de OAuth, ver [Desarrollo local, Google](desarrollo-local.md#google-inicio-de-sesión).

## 6. Proteger `main`

GitHub > Settings > Branches, regla para `main`:

- Exigir pull request con 0 aprobaciones ("Require approvals" sin marcar).
- Exigir los checks `backend`, `frontend` y `docker`. Solo aparecen en el buscador después de que el workflow haya corrido una vez (abrir el pull request lo ejecuta).
- Marcar "Do not allow bypassing the above settings".

Vercel no espera al CI, así que esta regla es la que impide publicar un cambio roto.

## Después del primer arranque

Entrar con el administrador y quitar `ADMIN_EMAIL` y `ADMIN_PASSWORD` (las dos a la vez) en Render, y elegir guardar y desplegar.

## Límites del plan gratuito

El backend se duerme tras 15 minutos sin tráfico y tarda cerca de un minuto o más en despertar. Mientras duerme no corre la tarea que vence pedidos.
