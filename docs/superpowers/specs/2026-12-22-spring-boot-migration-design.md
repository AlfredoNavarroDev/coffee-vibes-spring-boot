# Migración de Coffee Vibes a Spring Boot — Diseño

**Fecha:** 2026-12-22
**Estado:** Aprobado, pendiente de plan de implementación

**Actualización 2026-12-26:** el esquema ya no lo gestiona Prisma sino Flyway, sobre una base vacía. Ver `2026-12-26-db-schema-flyway-design.md`, que prevalece en todo lo relativo a la base de datos (incluidos `Payment` 1:N y el estado `CANCELLED`).

## Propósito

Migrar el backend de Coffee Vibes (actualmente Express.js + Prisma + PostgreSQL) a
Spring Boot (Java), manteniendo el mismo contrato de API hacia el frontend Next.js
existente. Objetivo principal: pieza de portfolio/CV que demuestre dominio de
Spring Boot sobre un dominio de negocio real y completo (catálogo, usuarios,
auth, direcciones, pedidos, pagos), no un CRUD de juguete.

El repositorio `coffee-vibes-spring-boot` es independiente del original
`coffee_vibes` (Express). Este último no se toca.

## Restricciones

- El frontend Next.js **no se modifica**. La API nueva debe exponer los mismos
  endpoints, bajo el mismo prefijo `/api`, mismo contrato de request/response,
  mismo puerto (3000), mismo esquema de CORS y mismo flujo de auth (JWT propio
  emitido por el backend, login con Google vía verificación de `id_token`
  enviado desde el frontend — no OAuth2 redirect flow).
- `docker-compose.yml` actual (healthcheck a `/api/health`, variables de entorno,
  dependencia `frontend` → `backend` healthy) se mantiene funcional sin cambios
  de contrato, solo se reemplaza el `Dockerfile` del backend.
- Migración incremental por módulo: cada módulo debe quedar testeado y
  funcionando antes de encarar el siguiente.
- Despliegue a producción queda fuera de este diseño — se define más adelante.

## Criterios de éxito

- Los 6 módulos de dominio (catalog, users, auth, addresses, orders, payments)
  migrados con paridad funcional 1:1 contra el backend Express actual.
- Suite de tests en 3 capas (unit, integración con Testcontainers, e2e con
  MockMvc) por módulo.
- `docker-compose up` levanta frontend Next.js existente + backend Spring Boot
  nuevo sin cambios en el frontend.
- Swagger UI disponible en `/api-docs`, igual que ahora.

## Proyecto base (Spring Initializr)

Ya generado y descargado por el usuario (`start.spring.io`), pendiente de
colocar en el repo.

- **Build tool:** Maven
- **Language:** Java 21 (LTS)
- **Spring Boot:** versión estable generada por Initializr
- **Group:** `com.alfredontdev`
- **Artifact:** `coffee-vibes-backend`
- **Package base:** `com.alfredontdev.coffeevibes`
- **Packaging:** Jar

### Dependencias incluidas desde Initializr

| Dependencia | Reemplaza (Express) |
|---|---|
| Spring Web | Express routing |
| Spring Data JPA | Prisma ORM |
| PostgreSQL Driver | `pg` |
| Validation | `express-validator` |
| Spring Security | middleware JWT custom |
| Lombok | boilerplate manual de clases |
| Spring Boot DevTools | `nodemon` |

### Dependencias a agregar manualmente en `pom.xml`

| Dependencia | Reemplaza (Express) |
|---|---|
| `io.jsonwebtoken:jjwt-api` + `jjwt-impl` + `jjwt-jackson` | `jsonwebtoken` |
| `com.google.api-client:google-api-client` | `google-auth-library` |
| `com.mercadopago:sdk-java` | `mercadopago` |
| `org.springdoc:springdoc-openapi-starter-webmvc-ui` | `swagger-jsdoc` + `swagger-ui-express` |
| Testcontainers (postgresql module) | — (nuevo, para tests de integración) |

`bcrypt` no requiere dependencia nueva — Spring Security trae
`BCryptPasswordEncoder`.

## Estructura de paquetes

Package-by-feature, espejo 1:1 de los `modules/` actuales en Express:

```
com.alfredontdev.coffeevibes
├── catalog/      (Category, Product, ProductSize, ProductModifier)
├── users/        (User)
├── auth/         (login, register, Google login, filtro JWT)
├── addresses/    (Address)
├── orders/       (Order, OrderItem, OrderItemModifier)
├── payments/     (Payment, integración MercadoPago)
└── shared/       (SecurityConfig, GlobalExceptionHandler, JWT util, DTOs base)
```

Cada paquete de dominio contiene: `*.controller`, `*.service`, `*.repository`
(interface Spring Data JPA), `*.entity`, `*.dto`.

## Modelo de datos (origen: `prisma/schema.prisma`)

Entidades a mapear a JPA, con sus enums:

- `User` (role: `CUSTOMER`/`ADMIN`, `googleId` nullable, `password` nullable
  para cuentas solo-Google) — relación 1:N con `Address` y `Order`.
- `Address` — N:1 con `User`, 1:N con `Order`.
- `Category` — 1:N con `Product`.
- `Product` (`hasSizes`, `basePrice` como `Decimal(10,2)`) — N:1 `Category`,
  1:N `ProductSize`, `ProductModifier`, `OrderItem`.
- `ProductSize` (enum `SMALL`/`MEDIUM`/`LARGE`, único por producto+size).
- `ProductModifier`.
- `Order` (enums `DeliveryType`: `DELIVERY`/`LOCAL`, `OrderStatus`: `PENDING`→
  `PAID`→`PREPARING`→`READY`→`DELIVERED`) — N:1 `User`, N:1 `Address`
  opcional, 1:N `OrderItem`, 1:1 `Payment`.
- `OrderItem` — N:1 `Order`, `Product`, `ProductSize` opcional, 1:N
  `OrderItemModifier`.
- `OrderItemModifier` — N:1 `OrderItem`, `ProductModifier`.
- `Payment` (enum `PaymentStatus`: `PENDING`/`APPROVED`/`REJECTED`/`REFUNDED`,
  `mpPaymentId`/`mpPreferenceId` de MercadoPago) — 1:1 `Order`.

Todos los montos como `BigDecimal` con `@Column(precision=10, scale=2)`,
igual que `Decimal(10,2)` en Prisma.

## Orden de migración

Cada etapa queda funcionando y testeada antes de pasar a la siguiente:

1. **shared** — esqueleto del proyecto: `SecurityConfig`, filtro JWT,
   `GlobalExceptionHandler`, endpoint `/api/health`, conexión a Postgres,
   `application.yml` por profile.
2. **catalog** — sin auth ni dependencias de otros módulos, primer módulo
   para validar JPA + Postgres de punta a punta.
3. **users + auth** — entidad `User`, registro/login propio con bcrypt, login
   Google (verificación server-side de `id_token` con `google-api-client`),
   emisión de JWT propio. Todo lo que sigue depende de esto.
4. **addresses** — depende de `users`.
5. **orders** — depende de `users`, `addresses`, `catalog`.
6. **payments** — depende de `orders`, integra MercadoPago SDK.

## Infraestructura

- `/api/health` se mantiene como controller propio (`GET` →
  `{success:true,...}`), **no** se usa Spring Boot Actuator por ahora, para no
  tocar el healthcheck de `docker-compose.yml`.
- Todos los controllers bajo context path `/api`.
- `application.yml` con profiles `dev` y `prod`. Mismas variables de entorno
  que el backend actual: `DATABASE_URL` (separado en host/port/db/user/pass
  para el datasource de Spring), `JWT_SECRET`, `JWT_EXPIRES_IN`,
  `MP_ACCESS_TOKEN`, `MP_PUBLIC_KEY`, `GOOGLE_CLIENT_ID`, `CORS_ORIGIN`,
  `FRONTEND_URL`.
- CORS: orígenes desde `CORS_ORIGIN` (coma-separados), `credentials: true`. El
  origen debe coincidir exactamente con uno de la lista, no por prefijo como en
  Express.
- Nuevo `Dockerfile` multi-stage (build Maven → runtime JRE 21 slim) en lugar
  del Dockerfile Node. Puerto 3000 sin cambios.
- Frontend Next.js sin cambios.

## Testing

Tres capas por módulo:

- **Unit**: JUnit 5 + Mockito sobre la capa `service`, repository mockeado.
  Cubre lógica de negocio pura (ej. cálculo de `totalPrice`/`subtotal` en
  orders).
- **Integración**: `@DataJpaTest` por repository contra Postgres real vía
  Testcontainers — valida mapeo JPA y queries.
- **E2E**: `@SpringBootTest` + `MockMvc` por controller, incluyendo flujo de
  auth JWT real.

`spring-boot-starter-test` (incluido en Initializr) aporta JUnit, Mockito,
AssertJ y MockMvc. Testcontainers se agrega a mano.

## Fuera de alcance (este diseño)

- Estrategia de despliegue a producción — se define en una conversación
  aparte, después de tener el backend migrado y funcionando localmente.
