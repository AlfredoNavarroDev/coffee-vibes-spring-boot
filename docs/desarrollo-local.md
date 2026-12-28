# Levantar el proyecto en local y conectar los servicios

Guía para correr Coffee Vibes en una máquina de desarrollo y conectarlo a PostgreSQL, Neon, Google y Mercado Pago. Los comandos usan sintaxis Bash (en Windows, Git Bash).

## Requisitos

| Herramienta | Para qué |
|-------------|----------|
| JDK 21 | Backend |
| Node.js 20 o superior | Frontend |
| Docker | PostgreSQL local, Docker Compose y tests (Testcontainers) |
| `cloudflared` (opcional) | Recibir en local el webhook de Mercado Pago |

PostgreSQL debe ser **15 o superior**.

## Opción A: desarrollo sin contenedores para el código

Es la forma más rápida de empezar: no necesita ningún servicio externo.

### 1. Base de datos

```bash
docker run -d --name coffeevibes-db -p 5432:5432 \
  -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=coffeevibes postgres:16
```

El backend crea el esquema y carga el catálogo de ejemplo con Flyway al arrancar. La base debe estar vacía: Flyway no migra una base que ya tiene tablas y no tiene su historial.

### 2. Backend (http://localhost:3000)

```bash
cd app/backend
CORS_ORIGIN=http://localhost:3001 \
ADMIN_EMAIL=admin@example.com ADMIN_PASSWORD=<contraseña-de-8-o-más> \
./mvnw spring-boot:run
```

El perfil `dev`, activo por defecto, ya apunta a la base del paso 1 y trae un `JWT_SECRET` de desarrollo. `ADMIN_EMAIL` y `ADMIN_PASSWORD` crean el primer administrador y se pueden quitar después del primer arranque.

`spring-boot:run` **no lee el archivo `.env`**. Para cargarlo:

```bash
set -a; source .env; set +a
./mvnw spring-boot:run
```

Con `source`, los valores con espacios o con `&` tienen que ir entre comillas. Si el `.env` apunta a una base que no es local, definir también `SPRING_PROFILES_ACTIVE=prod`.

Comprobación: `curl http://localhost:3000/api/health` responde `{"success":true,"message":"Coffee Vibes API running"}`.

### 3. Frontend (http://localhost:3001)

```bash
cd app/frontend
cp .env.example .env.local
npm install
npm run dev
```

> El recuadro de cuentas de prueba de la pantalla de login corresponde a una base de desarrollo concreta: el catálogo de ejemplo no crea usuarios. En una base nueva, registrar un cliente desde la aplicación y usar el administrador del paso 2.

## Opción B: Docker Compose

Compose levanta backend y frontend, pero **no incluye PostgreSQL**: la base de datos debe existir (por ejemplo, en Neon).

Hay dos archivos de variables:

- `app/backend/.env`: las del backend, que se leen al arrancar el contenedor.
- `app/.env`: `NEXT_PUBLIC_API_URL` y `NEXT_PUBLIC_GOOGLE_CLIENT_ID`, que quedan fijadas al **construir** el frontend. Si cambian, hay que reconstruir.

```bash
cp app/backend/.env.example app/backend/.env   # y completar los valores
cp app/.env.example app/.env                   # y completar los valores
cd app
docker compose up --build
```

El backend corre con el perfil `prod`, así que necesita `JWT_SECRET` y los datos de la base.

Para usar el PostgreSQL de la opción A desde el contenedor (Docker Desktop):

```
DB_URL=jdbc:postgresql://host.docker.internal:5432/coffeevibes
DB_USER=postgres
DB_PASSWORD=postgres
```

## Conectar los servicios

### Neon (PostgreSQL)

1. Crear una base **nueva** en Neon. No reutilizar la de la versión Express: el arranque falla si la base ya tiene tablas.
2. Copiar la cadena de **conexión directa** (host sin `-pooler`): Flyway toma un bloqueo de sesión que el pooler en modo transacción no garantiza.
3. Convertirla a formato JDBC y definir en `app/backend/.env`:

   ```
   DB_URL=jdbc:postgresql://<host>/<base>?sslmode=require
   DB_USER=<usuario>
   DB_PASSWORD=<contraseña>
   JWT_SECRET=<secreto de 32 bytes o más, por ejemplo con: openssl rand -base64 48>
   SPRING_PROFILES_ACTIVE=prod
   ```

   Sin `SPRING_PROFILES_ACTIVE=prod`, `spring-boot:run` usa el perfil `dev`, cuyo `JWT_SECRET` es público: nunca usarlo contra Neon.
4. Arrancar el backend. Flyway crea el esquema y carga los productos de ejemplo.

### Google (inicio de sesión)

1. En [Google Cloud Console](https://console.cloud.google.com/apis/credentials), crear un "ID de cliente de OAuth" de tipo **Aplicación web**.
2. En "Orígenes autorizados de JavaScript", añadir `http://localhost:3001`. No se necesita URI de redirección ni secreto de cliente.
3. Poner el mismo ID en los dos lados:
   - Backend: `GOOGLE_CLIENT_ID`
   - Frontend: `NEXT_PUBLIC_GOOGLE_CLIENT_ID` (en `app/frontend/.env.local`, o en `app/.env` con Compose)

El frontend obtiene el `id_token` de Google y el backend lo verifica antes de emitir su propio JWT.

### Mercado Pago

Para probar pagos sin dinero real se usan dos **usuarios de prueba**, un vendedor y un comprador.

1. En el [panel de desarrolladores](https://www.mercadopago.com.pe/developers/panel/app), crear una aplicación y, dentro de ella, las dos cuentas de prueba (vendedor y comprador, país Perú).
2. Iniciar sesión con el **vendedor de prueba**, crear su aplicación y copiar su Access Token de producción.
3. Definir en el backend:

   ```
   MP_ACCESS_TOKEN=<token del vendedor de prueba>
   APP_MP_SANDBOX=false
   FRONTEND_URL=http://localhost:3001
   ```

4. Pagar desde la aplicación e iniciar sesión en Mercado Pago con el **comprador de prueba**, usando las [tarjetas de prueba](https://www.mercadopago.com.pe/developers/es/docs/checkout-pro/additional-content/your-integrations/test/cards). El nombre del titular decide el resultado: `APRO` aprueba, `OTHE` rechaza y `CONT` deja el cobro en revisión.

Con `APP_MP_SANDBOX=true` (el valor del perfil `dev`) se usa el enlace de sandbox, en el que el formulario de tarjeta falló en la prueba del 2026-12-27.

### Webhook de Mercado Pago

Sin webhook, el botón "Ya pagué, verificar" del detalle del pedido confirma un pago. Los **reembolsos** y contracargos de un pedido que ya está pagado solo llegan por webhook.

1. Abrir un túnel hacia el backend:

   ```bash
   cloudflared tunnel --url http://localhost:3000
   ```

2. Con la sesión del vendedor de prueba, en su aplicación, abrir "Webhooks", modo productivo.
3. Elegir el evento "Pagos" y la URL `https://<túnel>/api/payments/webhook`.
4. Copiar la clave secreta del panel en `MP_WEBHOOK_SECRET` y reiniciar el backend (`docker compose up -d backend` con Compose).

La URL del túnel cambia cada vez que se arranca, así que hay que actualizarla en el panel.

## Variables de entorno

### Backend (`app/backend/.env`)

| Variable | Uso |
|----------|-----|
| `DB_URL` | URL JDBC de PostgreSQL |
| `DB_USER`, `DB_PASSWORD` | Credenciales de la base de datos |
| `JWT_SECRET` | Clave HS256, mínimo 32 bytes |
| `JWT_EXPIRES_IN` | Vigencia del token (por defecto `24h`) |
| `GOOGLE_CLIENT_ID` | Verificación del `id_token` de Google |
| `CORS_ORIGIN` | Orígenes permitidos, separados por comas. Coincidencia exacta (esquema, host y puerto), sin comodines |
| `MP_ACCESS_TOKEN` | Token de la API de Mercado Pago. El backend arranca sin él, pero los pagos fallan |
| `MP_WEBHOOK_SECRET` | Clave secreta del webhook. Sin ella el webhook responde 401 |
| `APP_MP_SANDBOX` | `true` para usar el enlace de pago de sandbox (por defecto `false`; el perfil `dev` lo activa) |
| `ORDER_PAYMENT_TTL` | Tiempo para pagar un pedido (por defecto `60m`; un número sin unidad son minutos) |
| `FRONTEND_URL` | URL a la que vuelve Mercado Pago (por defecto `http://localhost:3001`) |
| `PORT` | Puerto (por defecto `3000`) |
| `SERVER_FORWARD_HEADERS_STRATEGY` | `native` solo detrás de un proxy de confianza, para que el límite de peticiones vea la dirección del cliente |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Opcionales, las dos o ninguna. Crean el primer administrador si no existe ninguno. El email necesita un dominio con punto y la contraseña 8 caracteres o más. Si el email ya es de un cliente, no se crea y se registra un aviso |
| `ADMIN_NAME` | Nombre de ese administrador (por defecto `Admin`) |

### Frontend (`app/frontend/.env.local`, o `app/.env` con Compose)

| Variable | Uso |
|----------|-----|
| `NEXT_PUBLIC_API_URL` | URL de la API (por defecto `http://localhost:3000/api`) |
| `NEXT_PUBLIC_GOOGLE_CLIENT_ID` | ID de cliente de OAuth de Google |

## Tests

Requieren Docker corriendo: Testcontainers levanta un PostgreSQL vacío que Flyway migra.

```bash
cd app/backend
./mvnw test
```

## Problemas frecuentes

| Síntoma | Causa probable |
|---------|----------------|
| El arranque falla en Flyway | La base ya tenía tablas; usar una vacía |
| El navegador bloquea las peticiones por CORS | `CORS_ORIGIN` no coincide exactamente con la URL del frontend |
| El botón de Google no aparece o da error de origen | Falta `NEXT_PUBLIC_GOOGLE_CLIENT_ID` o el origen en Google Cloud |
| El webhook responde 401 | `MP_WEBHOOK_SECRET` vacío o distinto del que muestra el panel |
| "Una de las partes con la que intentas hacer el pago es de prueba" | Se mezclan usuarios reales y de prueba |
| 429 "Demasiados intentos" al iniciar sesión | Límite por minuto de `/auth/*`; esperar un minuto |
