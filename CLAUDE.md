# Coffee Vibes — Migración Express → Spring Boot

## Qué es este repo

Migración del backend de Coffee Vibes (Express + Prisma + PostgreSQL) a Spring Boot, manteniendo el **mismo contrato de API** para el frontend Next.js existente. Es pieza de portfolio/CV: dominio real y completo (catálogo, usuarios, auth, direcciones, pedidos, pagos), no un CRUD de juguete.

- Repo independiente del original `coffee_vibes` (Express); ese no se toca.
- Spec aprobado: `docs/superpowers/specs/2026-12-22-spring-boot-migration-design.md` (autoridad máxima; ante conflicto, manda el spec).
- Planes de implementación: `docs/superpowers/plans/` (uno por etapa).

## Estructura

```
app/
├── backend/                  Spring Boot (Java 21, Maven) — código nuevo
├── frontend/                 Next.js — adaptado al backend Spring; se puede modificar
├── legacy-backend-express/   Backend Express original — referencia de contrato, NO se modifica
└── docker-compose.yml        healthcheck a /api/health; se mantiene sin cambios de contrato
docs/superpowers/{specs,plans}/
```

## Stack

Java 21 · Spring Boot 4.2.1 · Maven (`./mvnw`) · Spring Data JPA/Hibernate · Flyway · Spring Security + JWT (jjwt 0.12.x) · Validation · Lombok · springdoc-openapi · JUnit 5 + Mockito + MockMvc · Testcontainers (PostgreSQL) · `com.mercadopago:sdk-java` (pagos). Más adelante: `google-api-client` (login Google).

Package base: `com.alfredontdev.coffeevibes`. Package-by-feature, espejo de `modules/` de Express:
`catalog/ users/ auth/ addresses/ orders/ payments/ shared/`. Cada módulo: `controller`, `service`, `repository`, `entity`, `dto`.

## Contrato que NO se puede romper (viene de Express)

- Todo bajo context path `/api`, puerto 3000.
- `GET /api/health` → `{"success":true,"message":"Coffee Vibes API running"}`. Controller propio, **no** Actuator (el healthcheck del compose depende de esto).
- Errores: `{"success":false,"error":{"code","message","details?"}}`. Validación: 400 `VALIDATION_ERROR` / "Datos inválidos" con `details:[{field,message}]`. 401 `UNAUTHORIZED`, 403 `FORBIDDEN`, 500 `INTERNAL_ERROR`. Los mensajes en español se copian literal del Express.
- JWT propio HS256, claims `{id, email, role}` (`CUSTOMER`/`ADMIN`), header `Authorization: Bearer`. Login Google = verificación server-side del `id_token` enviado por el frontend (no OAuth redirect).
- CORS: orígenes desde `CORS_ORIGIN` (coma-separados), coincidencia exacta, `credentials: true`.
- Montos como `BigDecimal` `@Column(precision=10, scale=2)`.
- Ante duda del contrato de un endpoint, leer el código en `app/legacy-backend-express/src/modules/<modulo>/` y el `prisma/schema.prisma`.
- Express ya no es compatible con la base de datos: queda solo como referencia de contrato.

## Base de datos

Postgres en Neon, sobre una base **nueva y vacía**. El esquema es de Spring y se gestiona con **Flyway**: `app/backend/src/main/resources/db/migration` (esquema) y `db/seed` (catálogo de ejemplo; la aplicación carga las dos, también en producción). `ddl-auto=validate`. Una migración aplicada no se edita: se agrega otra. Requiere PostgreSQL 15 o superior (`ON DELETE SET NULL (columna)`). Para migrar contra Neon usar la conexión directa (host sin `-pooler`). Diseño: `docs/superpowers/specs/2026-12-26-db-schema-flyway-design.md`.

`DATABASE_URL` de Express no sirve en JDBC: se separa en `DB_URL` (`jdbc:postgresql://host:5432/db?sslmode=require`), `DB_USER`, `DB_PASSWORD`. Otras env vars: `JWT_SECRET` (≥32 bytes), `JWT_EXPIRES_IN`, `MP_ACCESS_TOKEN`, `MP_WEBHOOK_SECRET`, `GOOGLE_CLIENT_ID`, `CORS_ORIGIN`, `FRONTEND_URL`, `ORDER_PAYMENT_TTL` y, para crear el primer administrador, `ADMIN_EMAIL`, `ADMIN_PASSWORD` (mínimo 8 caracteres) y `ADMIN_NAME` (opcional). Nunca commitear `.env` ni credenciales.

## Orden de migración (cada etapa testeada antes de la siguiente)

1. **shared** — Plan 1 (`2026-12-22-plan-1-shared-skeleton.md`): config por profile, health, errores, JWT, Security, CORS, Swagger, Dockerfile. **Listo** (mergeado).
2. **catalog** — Plan 2 (`2026-12-22-plan-2-catalog.md`): productos y categorías. **Listo.**
3. **users + auth** — Plan 3 (`2026-12-26-plan-3-users-auth.md`): registro, login, login con Google, perfil y listado de usuarios. **Listo** (PR #3, mergeado).
4. **addresses** — Plan 5 (`2026-12-26-plan-5-addresses.md`): direcciones de entrega. **Listo.**
5. **orders** — Plan 6 (`2026-12-26-plan-6-orders.md`): pedidos, stock y estados. **Listo.**
6. **payments** — Plan 7 (`2026-12-26-plan-7-payments.md`): preferencias de Mercado Pago, verificación, webhook firmado y vencimiento de pedidos. **Listo.**

Desplegado (2026-12-31): Render (backend, `render.yaml`), Vercel (frontend) y Neon; URL de la demo en el README. CI en `.github/workflows/ci.yml`. Guía en `docs/despliegue.md`.

## Convenciones

- **Antes de escribir o modificar código Java**, invocar las skills `spring-boot-pro` (SOLID, DTOs con validation, excepciones propias, tests en 3 capas) y `ponytail` (el cambio más pequeño que resuelva completo, sin sobreingeniería). Aplica también a los subagentes: el controlador lo indica en cada encargo. Si chocan, mandan el spec y las convenciones de este archivo: `ponytail` no recorta validaciones, tests ni manejo de errores.
- Tests por módulo: unit (Mockito sobre service), integración (`@DataJpaTest` + Testcontainers), e2e (`@SpringBootTest` + MockMvc). Requieren Docker corriendo.
- TDD: test que falla primero, luego implementación mínima.
- Spring Boot 4 cambió paquetes (Jackson 3 = `tools.jackson.databind`; las anotaciones `com.fasterxml.jackson.annotation` siguen igual; test slices en `org.springframework.boot.<starter>.test.autoconfigure`). Si un import no resuelve, buscar el equivalente real en el jar; no cambiar el diseño.
- YAGNI: no agregar dependencias ni código de etapas futuras.
- Lanzar `NotFoundException`/`ConflictException`/`UnauthorizedException`, `BadRequestException` o `ForbiddenException` (en `shared/error`) en vez de `new AppException(...)` repetido; añadir otra excepción propia solo cuando haya un segundo uso.
- Swagger UI en `/api/api-docs` y JSON OpenAPI en `/api/v3/api-docs` (el prefijo `/api` viene del context path).
- Tests de integración y e2e corren contra Flyway sobre un PostgreSQL vacío (`PostgresTestContainerConfig`). Usan solo `db/migration`; `db/seed` se carga únicamente en `SeedCatalogTest`. Las entidades usan identificadores entrecomillados (`globally_quoted_identifiers`) y `PhysicalNamingStrategyStandardImpl`: el esquema conserva los nombres de Prisma.

## Versionado

**Regla:** todo cambio de código o configuración actualiza la versión de lo que toca, en la misma rama que el cambio. Cambios solo de documentación o tests no suben versión.

| Qué cambia | Dónde se actualiza |
|---|---|
| Backend | `app/backend/pom.xml` y `OpenApiConfig.java` (deben coincidir) |
| Frontend | `app/frontend/package.json` y su lockfile |
| Repo/proyecto | tag de git `vX.Y.Z`, igual a la versión del backend; se crea tras el merge a `main` y solo si el usuario lo pide |

SemVer: PATCH = corrección de bug; MINOR = funcionalidad compatible; MAJOR = cambio que rompe el contrato o el despliegue. Se sube una vez por rama, no por commit.

Backend durante la migración (la `3.0.0` es la tercera generación: `irds` fue la 1.x y el Express la 2.x, aunque su `package.json` diga `1.0.0`): `3.0.0-alpha.1` catalog, `alpha.2` users + auth, `alpha.2.1` esquema con Flyway, `alpha.3` addresses, `alpha.4` orders, `3.0.0-beta.1` payments, `3.0.0` cuando todo esté probado con el frontend. Correcciones dentro de una etapa ya cerrada suben un sufijo (`3.0.0-alpha.1.1`).

El frontend se versiona aparte (hoy `1.1.0`) y solo sube si se modifica.

## README

**Norma:** todo cambio fuerte actualiza `README.md` en la misma rama que el cambio. Cuenta como cambio fuerte: cerrar una etapa de la migración; añadir, quitar o cambiar endpoints; cambiar el stack, la estructura de carpetas, las variables de entorno o la forma de levantar, probar o desplegar el proyecto. Correcciones de bugs y refactors internos que no alteran nada de lo descrito en el README no lo requieren.

## Pendientes

`docs/pendientes.md` registra lo que se difirió a propósito (deuda técnica, diferencias de contrato aceptadas, riesgos de producción).

**Norma:** al cerrar cada módulo, antes de abrir el PR final, revisar ese archivo: validar cada ítem abierto contra el código actual, pasar a "Resueltos" lo que ya se cerró (con commit o PR), descartar con motivo lo que ya no aplica, y registrar lo nuevo que haya surgido (qué es, por qué se difirió, en qué etapa tratarlo). Actualizar la fecha de "Última revisión". Es un cambio solo de documentación: no sube versión. Al empezar una etapa, leerlo para ver qué ítems le tocan.

**Frontend:** la migración ya terminó y el frontend se puede modificar. Un cambio del backend que obligue a cambiar el frontend se aplica o, si se difiere, se anota en `docs/cambios-frontend.md`.

## Reglas de trabajo con git

- **Commits sin coautor**: nunca agregar `Co-Authored-By` ni líneas de atribución a mensajes de commit (instrucción explícita del usuario).
- Mensajes en formato Conventional Commits (`feat(scope): ...`, `chore: ...`).
- Trabajar en ramas `feat/...`, no directo en `main`. No hacer push, merge ni publicar sin que el usuario lo pida.
- Existen commits viejos de broma en el historial de `main`; no reescribirlos.

## Cómo trabaja Claude aquí

- Idioma de respuesta: español. Modo caveman ultra viene del CLAUDE.md global del usuario; aplica al chat, **no** a archivos, código, commits ni docs (esos van en prosa normal).
- Flujo: spec → plan (`superpowers:writing-plans`) → ejecución por tareas con subagentes (`superpowers:subagent-driven-development`), revisión por tarea y revisión final.
- El estado de ejecución vive en el ledger git-ignored `.superpowers/sdd/<plan>/progress.md`. Tras compactar contexto, confiar en el ledger y en `git log`, no en la memoria.
- Los subagentes nunca despachan otros subagentes; el controlador no corrige código por su cuenta.
- Windows 11 + Git Bash/PowerShell; JDK en `C:\Users\Alfredo\.jdks\corretto-21.0.12`.
