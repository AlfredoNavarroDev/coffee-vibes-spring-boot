# Coffee Vibes

E-commerce de cafetería con catálogo, carrito, pedidos y pagos vía Mercado Pago.

Este repositorio es la migración del backend de **Express + Prisma** a **Spring Boot**, manteniendo el mismo contrato de API para que el frontend Next.js existente siga funcionando sin cambios.

## Estado de la migración

Versión actual del backend: `2.0.0-alpha.2`.

| Etapa | Módulos | Estado |
|-------|---------|--------|
| 1 | `shared`: configuración, health, errores, JWT, seguridad, CORS, Swagger, Docker | Completada |
| 2 | `catalog`: productos y categorías | Completada |
| 3 | `users` + `auth`: registro, login, Google, perfil, listado de usuarios | Completada |
| 4 | `addresses` | Pendiente |
| 5 | `orders` | Pendiente |
| 6 | `payments` (Mercado Pago) | Pendiente |

El backend Spring todavía no expone direcciones, pedidos ni pagos, así que el flujo de compra del frontend no funciona completo contra él. El backend Express original se conserva como referencia.

## Stack

| Capa | Tecnología |
|------|-----------|
| Frontend | Next.js 16 · React 19 · Tailwind v4 · Zustand · React Hook Form |
| Backend | Java 21 · Spring Boot 4 · Spring Data JPA/Hibernate · Maven |
| Base de datos | PostgreSQL (Neon), esquema gestionado con Prisma |
| Auth | Spring Security + JWT (jjwt) · login con Google |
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
│   │       └── shared/            # Seguridad, errores, configuración, health
│   ├── frontend/                  # Next.js
│   └── legacy-backend-express/    # Backend original: contrato de referencia y migraciones Prisma
└── docs/
    ├── superpowers/               # Especificaciones y planes por etapa
    ├── pendientes.md              # Deuda técnica y decisiones diferidas
    └── auditoria-base-de-datos.md
```

## API

Todas las rutas van bajo `/api`.

| Método y ruta | Acceso |
|---------------|--------|
| `GET /health` | Público |
| `POST /auth/register`, `/auth/login`, `/auth/google` | Público |
| `GET /auth/me` | Autenticado |
| `GET /products`, `/products/{id}`, `/categories` | Público |
| `POST /products`, `PUT /products/{id}`, `PATCH /products/{id}/stock`, `DELETE /products/{id}` | `ADMIN` |
| `POST /categories`, `PUT /categories/{id}` | `ADMIN` |
| `GET /users` | `ADMIN` |

La autenticación usa el header `Authorization: Bearer <token>`. Los errores tienen este formato:

```json
{ "success": false, "error": { "code": "VALIDATION_ERROR", "message": "Datos inválidos", "details": [] } }
```

Con el backend levantado, Swagger UI está en `http://localhost:3000/api/api-docs` y el JSON de OpenAPI en `http://localhost:3000/api/v3/api-docs`.

## Levantar en desarrollo

**Prerrequisitos:** JDK 21, Node.js y Docker.

Los comandos usan sintaxis Bash (en Windows, Git Bash).

### 1. Base de datos

Spring no crea el esquema (`ddl-auto=validate`): hay que aplicar antes las migraciones de Prisma.

```bash
docker run -d --name coffeevibes-db -p 5432:5432 \
  -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=coffeevibes postgres:16

cd app/legacy-backend-express
npm ci
DATABASE_URL=postgresql://postgres:postgres@localhost:5432/coffeevibes npx prisma migrate deploy
```

### 2. Backend (http://localhost:3000)

```bash
cd app/backend
CORS_ORIGIN=http://localhost:3001 ./mvnw spring-boot:run
```

El perfil `dev`, activo por defecto, ya apunta a la base de datos del paso anterior y trae un `JWT_SECRET` de desarrollo. `spring-boot:run` **no lee el archivo `.env`**: cualquier otra variable se pasa por el entorno.

### 3. Frontend (http://localhost:3001)

```bash
cd app/frontend
cp .env.local.example .env.local
npm install
npm run dev
```

## Levantar con Docker Compose

Compose levanta backend y frontend, pero **no incluye PostgreSQL**: la base de datos debe existir y tener el esquema aplicado.

```bash
cp app/backend/.env.example app/backend/.env   # y completar los valores
cd app
docker compose up --build
```

El backend usa el perfil `prod` dentro del contenedor. Para el login con Google en el frontend, definir `NEXT_PUBLIC_GOOGLE_CLIENT_ID` en el entorno o en `app/.env` antes de construir.

## Variables de entorno

**Backend** (ver `app/backend/.env.example`):

| Variable | Uso |
|----------|-----|
| `DB_URL` | URL JDBC, `jdbc:postgresql://host:5432/db?sslmode=require` en Neon |
| `DB_USER`, `DB_PASSWORD` | Credenciales de la base de datos |
| `JWT_SECRET` | Clave HS256, mínimo 32 bytes |
| `JWT_EXPIRES_IN` | Vigencia del token (por defecto `24h`) |
| `GOOGLE_CLIENT_ID` | Verificación del `id_token` de Google |
| `CORS_ORIGIN` | Orígenes permitidos, separados por comas |
| `PORT` | Puerto (por defecto `3000`) |

Las variables de Mercado Pago (`MP_ACCESS_TOKEN`, `MP_PUBLIC_KEY`) y las URLs `FRONTEND_URL` y `BACKEND_URL` se usarán en la etapa de pagos.

**Frontend** (`app/frontend/.env.local`, ver `.env.local.example`): `NEXT_PUBLIC_API_URL`, `NEXT_PUBLIC_GOOGLE_CLIENT_ID`.

## Tests

Requieren Docker corriendo, porque Testcontainers levanta PostgreSQL y le aplica las migraciones de Prisma.

```bash
cd app/backend
./mvnw test
```

## Modelo de datos

`User` → `Address` → `Order` → `OrderItem` → `Product` / `ProductSize` / `ProductModifier`
`Order` → `Payment` (Mercado Pago)

- Roles: `CUSTOMER` | `ADMIN`
- Estados de pedido: `PENDING → PAID → PREPARING → READY → DELIVERED`
- Tamaños: `SMALL` | `MEDIUM` | `LARGE`
