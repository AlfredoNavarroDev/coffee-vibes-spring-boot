# Despliegue y CI/CD: diseño

**Fecha:** 2026-12-30 · **Estado:** diseño aprobado en conversación; spec pendiente de revisión.

## Objetivo

Que cualquier persona pueda probar Coffee Vibes desde un enlace, registrarse, hacer un pedido y pagarlo con Mercado Pago en modo prueba, y que cada cambio pase por CI antes de desplegarse. El costo debe ser cero.

## Alojamiento

| Pieza | Servicio | Configuración |
|---|---|---|
| Base de datos | Neon (gratis) | Base nueva y vacía, en la región más cercana a la de Render |
| Backend | Render (web service gratis) | `render.yaml` en la raíz, con el Dockerfile de `app/backend` |
| Frontend | Vercel (gratis) | Raíz del proyecto `app/frontend`, Node 22 |

Alternativas descartadas: Render de pago (unos 7 USD al mes) y Google Cloud Run (pide cuenta de facturación).

### Backend en Render

`render.yaml` declara:

- `runtime: docker`, `plan: free`, `rootDir: app/backend`, rama `main`.
- `healthCheckPath: /api/health`.
- `autoDeployTrigger: checksPass`.
- `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=70`, para los 512 MB de la instancia.
- `APP_MP_SANDBOX=false` y `SERVER_FORWARD_HEADERS_STRATEGY=native`. El modo prueba lo dan las credenciales del vendedor de prueba; con `true` se usa el enlace de sandbox, en el que el formulario de tarjeta falló (`docs/desarrollo-local.md`).
- Los secretos con `sync: false`, de modo que sus valores se escriben en el panel y nunca en el repositorio: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `MP_ACCESS_TOKEN`, `MP_WEBHOOK_SECRET`, `GOOGLE_CLIENT_ID`, `CORS_ORIGIN`, `FRONTEND_URL`, `ADMIN_EMAIL`, `ADMIN_PASSWORD` y `ADMIN_NAME`.

`DB_URL` usa la conexión directa de Neon (host sin `-pooler`) con `sslmode=require`, porque Flyway migra al arrancar. `JWT_SECRET` lo genera Render (`generateValue: true`).

El puerto no necesita cambios: la aplicación ya lee `PORT`. La región se fija al crear el servicio y después no se puede cambiar.

### Frontend en Vercel

Variables `NEXT_PUBLIC_API_URL` (URL de Render terminada en `/api`) `NEXT_PUBLIC_GOOGLE_CLIENT_ID` y `NEXT_PUBLIC_SITE_URL` (la usan `robots.ts` y `sitemap.ts`). Vercel despliega `main` desde Git sin esperar al CI; por eso `main` debe exigir los checks antes del merge.

### Servicios externos

- Mercado Pago: credenciales del vendedor de prueba y webhook apuntando a `https://<servicio>.onrender.com/api/payments/webhook`.
- Google: añadir el dominio de Vercel a los orígenes autorizados del cliente.
- `CORS_ORIGIN` y `FRONTEND_URL`: el dominio de producción de Vercel.

## CI/CD

Un solo workflow, `.github/workflows/ci.yml`, en cada pull request y en cada push a `main`. Tres trabajos independientes:

| Trabajo | Pasos |
|---|---|
| `backend` | JDK 21 (Temurin) con caché de Maven; `./mvnw -B verify` en `app/backend`. Testcontainers usa el Docker del runner `ubuntu-latest`. Hoy `mvnw` está en git sin permiso de ejecución (`100644`): se marca como ejecutable. |
| `frontend` | Node 22 con caché de npm; `npm ci`, `npm run lint`, `npm run build` en `app/frontend`. |
| `docker` | `docker build app/backend`, sin publicar la imagen. |

El workflow no usa secretos ni hooks de despliegue: Render observa el resultado de los checks y Vercel despliega por su cuenta. Los filtros por ruta quedan fuera a propósito, para que los checks obligatorios existan en todos los pull requests.

Si `lint` o algún test falla hoy, se corrige como parte de este trabajo.

La protección de `main` (exigir los tres checks) la activa el usuario en GitHub.

## Cambios en el código

1. **Quitar el recuadro "Cuentas de prueba"** de `components/auth/login-form.tsx`, la tabla equivalente de `app/frontend/README.md` y la nota de `docs/desarrollo-local.md`. El administrador de producción usa una contraseña nueva y no se publica.
2. **Aviso de arranque en frío** en `lib/api-client.ts`: si una petición tarda más de 5 segundos, se muestra un único aviso ("El servidor está despertando, puede tardar un minuto") que se cierra cuando no queda ninguna petición lenta, haya respondido bien o con error. No se añade ningún ping periódico.
3. **Versiones:** backend `3.0.1` (`pom.xml` y `OpenApiConfig.java`), frontend `1.1.0`.
4. **Documentación:** `README.md` (enlaces, Swagger, cómo registrarse y pagar en modo prueba), `docs/desarrollo-local.md` si cambia algo del arranque local, `CLAUDE.md` (el despliegue deja de estar fuera de alcance) y `docs/pendientes.md`.

No cambia el contrato de la API.

## Verificación

Antes del merge: el workflow en verde sobre el pull request.

Con todo desplegado:

1. `GET /api/health` responde y Swagger carga.
2. El backend arranca dentro de 512 MB; anotar cuánto tarda en despertar.
3. Desde una ventana privada: registro, pedido, pago de prueba y pedido en `PAID`. Si Mercado Pago exige iniciar sesión con un comprador de prueba, decidir con el usuario si se publica esa cuenta en el README.
4. El webhook firmado llega y responde 200.
5. El límite de peticiones distingue clientes por su IP real. Render tiene proxies delante y la estrategia `native` puede no bastar; si todos comparten contador, se corrige antes de publicar el enlace.
6. El login con Google funciona desde el dominio de Vercel.
7. El administrador entra al panel. Después, quitar `ADMIN_EMAIL` y `ADMIN_PASSWORD`.

## Riesgos aceptados

- La instancia se duerme tras 15 minutos sin tráfico y tarda cerca de un minuto o más en despertar. Mientras duerme no corre la tarea que vence pedidos, y el primer aviso del webhook puede fallar; Mercado Pago lo reintenta y el frontend también verifica el pago.
- Es una demo abierta: un visitante puede crear pedidos que reservan stock hasta que vencen.
- Swagger queda público.
- Las cuotas gratuitas de Render, Neon y Vercel pueden cambiar o agotarse.

## Quién hace qué

El usuario crea las cuentas en Neon, Render y Vercel, escribe los secretos en sus paneles y configura Mercado Pago, Google y la protección de rama. El repositorio aporta el código, el workflow, `render.yaml` y la guía paso a paso.

## Fuera de alcance

Dominio propio, previews de Vercel contra el backend (CORS los rechaza), publicación de imágenes en un registro, entorno de pruebas separado y refresh tokens.
