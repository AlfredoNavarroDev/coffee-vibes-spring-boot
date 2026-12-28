# Coffee Vibes

E-commerce de cafetería con catálogo, carrito, pedidos y pagos vía Mercado Pago.

Este repositorio es la migración del backend de **Express + Prisma** a **Spring Boot**, manteniendo el contrato de API del frontend Next.js existente, que se adaptó a las diferencias (estado `CANCELLED`, reglas de estados, límites del pedido y cobros en revisión).

## Historia del proyecto

Esta es la tercera generación de Coffee Vibes. La versión mayor identifica la generación.

| Versión | Repositorio | Tecnología |
|---------|-------------|------------|
| 1.x | [irds](https://github.com/AlfredoTec/irds) | Proyecto original, con vistas EJS |
| 2.x | [coffee_vibes](https://github.com/AlfredoNavarroDev/coffee_vibes) | Express + Prisma y frontend Next.js |
| 3.x | Este repositorio | Spring Boot con el frontend Next.js adaptado |

## Estado de la migración

Versión actual del backend: `3.0.0-beta.1.1`; del frontend, `0.2.0`.

| Etapa | Módulos | Estado |
|-------|---------|--------|
| 1 | `shared`: configuración, health, errores, JWT, seguridad, CORS, Swagger, Docker | Completada |
| 2 | `catalog`: productos y categorías | Completada |
| 3 | `users` + `auth`: registro, login, Google, perfil, listado de usuarios | Completada |
| 4 | `addresses`: direcciones de entrega y dirección por defecto | Completada |
| 5 | `orders`: pedidos, reserva de stock y estados | Completada |
| 6 | `payments`: pagos con Mercado Pago, webhook y vencimiento de pedidos | Completada |

El frontend está adaptado al backend nuevo; falta probarlo en el navegador, con Google y con Mercado Pago (ver `docs/cambios-frontend.md`). La integración con Mercado Pago todavía no se ha probado contra Mercado Pago (ver `docs/pendientes.md`). El backend Express original se conserva solo como referencia de contrato: ya no es compatible con la base de datos.

## Stack

| Capa | Tecnología |
|------|-----------|
| Frontend | Next.js 16 · React 19 · Tailwind v4 · Zustand · React Hook Form |
| Backend | Java 21 · Spring Boot 4 · Spring Data JPA/Hibernate · Maven |
| Base de datos | PostgreSQL 15+ (Neon), esquema gestionado con Flyway |
| Auth | Spring Security + JWT (jjwt) · login con Google |
| Pagos | Mercado Pago (`sdk-java`) |
| Documentación de API | springdoc-openapi (Swagger UI) |
| Tests | JUnit 5 · Mockito · MockMvc · Testcontainers |
| Deploy | Docker Compose (backend + frontend) |

## Estructura

```
├── app/
│   ├── docker-compose.yml
│   ├── backend/                   # Spring Boot
│   │   └── src/main/java/com/alfredontdev/coffeevibes/
│   │       ├── auth/              # Registro, login, Google
│   │       ├── users/             # Usuarios
│   │       ├── catalog/           # Productos y categorías
│   │       ├── addresses/         # Direcciones de entrega
│   │       ├── orders/            # Pedidos y sus estados
│   │       ├── payments/          # Mercado Pago: cobros, webhook y vencimiento
│   │       └── shared/            # Seguridad, errores, configuración, health
│   ├── frontend/                  # Next.js
│   └── legacy-backend-express/    # Backend original: solo referencia de contrato
└── docs/
    ├── superpowers/               # Especificaciones y planes por etapa
    ├── pendientes.md              # Deuda técnica y decisiones diferidas
    ├── auditoria-base-de-datos.md
    └── cambios-frontend.md        # Cambios del frontend y comprobaciones pendientes
```

## API

Todas las rutas van bajo `/api`.

| Método y ruta | Acceso |
|---------------|--------|
| `GET /health` | Público |
| `POST /auth/register`, `/auth/login`, `/auth/google` | Público |
| `GET /auth/me` | Autenticado |
| `GET /addresses`, `/addresses/{id}`, `POST /addresses`, `PUT` y `DELETE /addresses/{id}` | Autenticado, solo las propias |
| `GET /products`, `/products/{id}`, `/categories` | Público |
| `POST /products`, `PUT /products/{id}`, `PATCH /products/{id}/stock`, `DELETE /products/{id}` | `ADMIN` |
| `POST /categories`, `PUT /categories/{id}` | `ADMIN` |
| `GET /users` | `ADMIN` |
| `GET /orders`, `/orders/{id}` | Autenticado: el cliente ve los suyos, `ADMIN` todos |
| `POST /orders` | Autenticado |
| `PATCH /orders/{id}/status` | `ADMIN` |
| `POST /payments/create-preference` | Autenticado, dueño del pedido |
| `GET /payments/{orderId}` | Autenticado, dueño del pedido |
| `POST /payments/verify/{orderId}` | Autenticado, dueño del pedido |
| `POST /payments/webhook` | Público, con firma de Mercado Pago |

Crear un pedido reserva el stock, y solo cancelarlo lo devuelve. Los precios se calculan en el servidor y el envío a domicilio cuesta 5.00.

| Estado actual | Puede pasar a |
|---------------|---------------|
| `PENDING` | `PAID`, `CANCELLED` |
| `PAID` | `PREPARING`, `READY`, `DELIVERED`, `CANCELLED` |
| `PREPARING` | `READY`, `DELIVERED` |
| `READY` | `DELIVERED` |
| `DELIVERED`, `CANCELLED` | ninguno |

Cancelar un pedido pagado lo hace un `ADMIN`: devuelve el stock, pero **no reembolsa nada**. El reembolso se hace a mano en Mercado Pago; si consta un cobro aprobado, el log lo recuerda con `Refund needed`.

Límites de un pedido: 20 líneas, 100 unidades por línea y 20 modificadores por línea (400 `VALIDATION_ERROR`). Un decimal en un campo entero del cuerpo (`"quantity": 1.5`) responde 400 `BAD_REQUEST`.

Mientras conste un cobro en revisión, `create-preference` responde 400 "Tu pago está en revisión". No elimina los cobros dobles: un checkout abierto antes sigue pudiendo pagarse, y el backend solo conoce el cobro en revisión si le llegó por el webhook o la verificación.

Cada cobro de Mercado Pago se procesa una sola vez, llegue por el webhook, por la verificación o por la tarea de vencimiento. Un rechazo no cambia el pedido y el stock sigue reservado. Los pedidos sin pagar se cancelan y devuelven su stock cuando pasan `ORDER_PAYMENT_TTL` más 15 minutos (la tarea corre cada 5 minutos), salvo que conste un cobro aprobado o en revisión, o que Mercado Pago no responda. Un cobro para un pedido cancelado o ya pagado se guarda y se registra en el log para reembolsarlo a mano, siempre que llegue el aviso del webhook (la verificación y el vencimiento solo consultan pedidos en `PENDING`). Los cobros creados más de 5 minutos antes que el pedido se ignoran: son de otro pedido que tuvo el mismo id.

La autenticación usa el header `Authorization: Bearer <token>`. Los errores tienen este formato:

```json
{ "success": false, "error": { "code": "VALIDATION_ERROR", "message": "Datos inválidos", "details": [] } }
```

`/auth/login`, `/auth/google` y `/auth/register` tienen un límite de peticiones por minuto y dirección, con un contador por ruta: 10, 10 y 5. Al superarlo responden 429 `TOO_MANY_REQUESTS` "Demasiados intentos, espera un momento". El contador está en memoria y usa la dirección de la conexión: detrás de un proxy (y puede que también detrás de Docker) varios usuarios comparten el mismo. Detrás de un proxy de confianza hay que definir `SERVER_FORWARD_HEADERS_STRATEGY=native`; sin proxy no se debe activar.

Con el backend levantado, Swagger UI está en `http://localhost:3000/api/api-docs` y el JSON de OpenAPI en `http://localhost:3000/api/v3/api-docs`. Son públicos también con el perfil `prod`.

## Levantar en desarrollo

**Prerrequisitos:** JDK 21, Node.js y Docker.

Los comandos usan sintaxis Bash (en Windows, Git Bash).

### 1. Base de datos

El backend crea el esquema con Flyway al arrancar, así que basta un PostgreSQL vacío.

```bash
docker run -d --name coffeevibes-db -p 5432:5432 \
  -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=coffeevibes postgres:16
```

Flyway no migra una base que ya tiene tablas y no tiene su historial. Si la base local se creó antes con las migraciones de Prisma, hay que usar una nueva.

### 2. Backend (http://localhost:3000)

```bash
cd app/backend
CORS_ORIGIN=http://localhost:3001 ./mvnw spring-boot:run
```

El perfil `dev`, activo por defecto, ya apunta a la base de datos del paso anterior y trae un `JWT_SECRET` de desarrollo. `spring-boot:run` **no lee el archivo `.env`**: cualquier otra variable se pasa por el entorno.

Para probar pagos, pasar además `MP_ACCESS_TOKEN` (credenciales de prueba) por el entorno.

### 3. Frontend (http://localhost:3001)

```bash
cd app/frontend
cp .env.example .env.local
npm install
npm run dev
```

## Levantar con Docker Compose

Compose levanta backend y frontend, pero **no incluye PostgreSQL**: la base de datos debe existir; el backend crea el esquema.

Hay dos archivos de variables:

- `app/backend/.env`: las del backend, que se leen al arrancar el contenedor.
- `app/.env`: `NEXT_PUBLIC_API_URL` y `NEXT_PUBLIC_GOOGLE_CLIENT_ID`, que quedan fijadas al **construir** el frontend. Si cambian, hay que reconstruir. Sin definir `NEXT_PUBLIC_GOOGLE_CLIENT_ID`, Compose avisa de que la variable está vacía.

```bash
cp app/backend/.env.example app/backend/.env   # y completar los valores
cp app/.env.example app/.env                   # y completar los valores
cd app
docker compose up --build
```

El backend corre dentro del contenedor con un usuario sin privilegios y con el perfil `prod`, que usa el enlace de pago real de Mercado Pago. Para probar pagos con usuarios de prueba de Mercado Pago, usar el token del vendedor de prueba, dejar `APP_MP_SANDBOX` en `false` y pagar iniciando sesión con el comprador de prueba. `APP_MP_SANDBOX=true` usa el enlace de sandbox, en el que el formulario de tarjeta falló en la prueba del 2026-12-27.

## Configurar el webhook de Mercado Pago

1. En el panel de Mercado Pago, entrar en "Tus integraciones" y abrir "Webhooks".
2. Elegir el evento "Pagos" y la URL `https://<backend>/api/payments/webhook`.
3. Copiar la clave secreta que muestra el panel en `MP_WEBHOOK_SECRET`.

En local los avisos solo llegan con un túnel público hacia el puerto 3000 (por ejemplo, `cloudflared tunnel --url http://localhost:3000`) y esa URL configurada en el panel; con usuarios de prueba, en la aplicación del vendedor de prueba y en modo productivo. Sin túnel, el botón "Ya pagué, verificar" del detalle del pedido lo cubre.

## Conectar una base vacía de Neon

Requiere PostgreSQL 15 o superior.

1. Crear una base **nueva** en Neon. No reutilizar la de Express: Flyway se niega a migrar una base con tablas y el arranque falla.
2. Copiar la cadena de **conexión directa** (host sin `-pooler`): Flyway toma un bloqueo de sesión que el pooler en modo transacción no garantiza.
3. Definir las variables:
   - `DB_URL=jdbc:postgresql://<host>/<base>?sslmode=require`
   - `DB_USER=<usuario>`
   - `DB_PASSWORD=<contraseña>`
   - `JWT_SECRET=<secreto nuevo de 32 bytes o más>`, por ejemplo con `openssl rand -base64 48`
   - `SPRING_PROFILES_ACTIVE=prod`. Sin ella se usa el perfil `dev`, que trae un `JWT_SECRET` público de desarrollo: nunca usarlo contra Neon.
4. Para el primer administrador, definir además `ADMIN_EMAIL` (con dominio con punto, como exige el login) y `ADMIN_PASSWORD` (8 caracteres o más). Si `ADMIN_EMAIL` ya pertenece a un cliente, no se crea ningún administrador y se registra un aviso en el log.
5. Arrancar el backend. Flyway aplica V1 (esquema) y V2 (catálogo de ejemplo). V2 carga los 10 productos de ejemplo en cualquier base, incluida la de producción. Después del primer arranque, quitar `ADMIN_EMAIL` y `ADMIN_PASSWORD`.

## Variables de entorno

**Backend** (ver `app/backend/.env.example`):

| Variable | Uso |
|----------|-----|
| `DB_URL` | URL JDBC, `jdbc:postgresql://host:5432/db?sslmode=require` en Neon |
| `DB_USER`, `DB_PASSWORD` | Credenciales de la base de datos |
| `JWT_SECRET` | Clave HS256, mínimo 32 bytes |
| `JWT_EXPIRES_IN` | Vigencia del token (por defecto `24h`) |
| `GOOGLE_CLIENT_ID` | Verificación del `id_token` de Google |
| `CORS_ORIGIN` | Orígenes permitidos, separados por comas. Coincidencia exacta (esquema, host y puerto); no se admiten comodines |
| `MP_ACCESS_TOKEN` | Token de la API de Mercado Pago. El backend arranca sin él, pero los pagos fallan |
| `MP_WEBHOOK_SECRET` | Clave secreta del webhook. Sin ella el webhook responde 401 |
| `ORDER_PAYMENT_TTL` | Tiempo para pagar un pedido (por defecto `60m`; un número sin unidad son minutos y debe ser positivo) |
| `FRONTEND_URL` | URL del frontend, a la que vuelve Mercado Pago (por defecto `http://localhost:3001`) |
| `PORT` | Puerto (por defecto `3000`) |
| `APP_MP_SANDBOX` | `true` para que `initPoint` sea el enlace de sandbox (por defecto `false`; el perfil `dev` ya lo activa) |
| `SERVER_FORWARD_HEADERS_STRATEGY` | `native` detrás de un proxy de confianza, para que el límite de peticiones vea la dirección del cliente |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Opcionales. Crean el primer administrador si no existe ninguno (contraseña de 8 caracteres o más); definir las dos o ninguna. `ADMIN_EMAIL` debe tener el formato que exige el login (dominio con punto) o el arranque falla. Si el email ya es de un cliente, no se crea nada y se registra un aviso |
| `ADMIN_NAME` | Nombre de ese administrador (por defecto `Admin`) |

**Frontend** (`app/frontend/.env.local`, ver `.env.example`): `NEXT_PUBLIC_API_URL`, `NEXT_PUBLIC_GOOGLE_CLIENT_ID`.

## Tests

Requieren Docker corriendo, porque Testcontainers levanta un PostgreSQL vacío que Flyway migra.

```bash
cd app/backend
./mvnw test
```

## Modelo de datos

`User` → `Address` → `Order` → `OrderItem` → `Product` / `ProductSize` / `ProductModifier`
`Order` → `Payment` (Mercado Pago, 1:N: una fila por intento)
`Product` → `ProductType`

El pedido guarda copias de la dirección de entrega y de los nombres de producto, tamaño y modificador, para que el historial no cambie.

- Roles: `CUSTOMER` | `ADMIN`
- Estados de pedido: `PENDING → PAID → PREPARING → READY → DELIVERED`, más `CANCELLED`, desde `PENDING` o `PAID`
- Tipos de producto: `grano` | `molido` | `bebida` | `accesorio`
- Tamaños: `SMALL` | `MEDIUM` | `LARGE`
