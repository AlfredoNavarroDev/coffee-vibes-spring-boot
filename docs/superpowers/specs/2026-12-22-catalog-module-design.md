# Módulo catalog — diseño

Etapa 2 de la migración Express → Spring Boot. Subordinado al spec general
(`2026-12-22-spring-boot-migration-design.md`), que manda ante cualquier conflicto.
Fuente del contrato: `app/legacy-backend-express/src/modules/catalog/`,
`prisma/schema.prisma` y `app/frontend/src/services/catalog.service.ts`.

## Objetivo

Migrar productos y categorías con paridad funcional contra Express, validando JPA +
Postgres de punta a punta contra el esquema real de Prisma. Sin dependencias de otros
módulos de dominio.

## Endpoints (todos bajo el context path `/api`)

### Productos (`/products`)

| Método | Ruta | Acceso | Comportamiento |
|---|---|---|---|
| GET | `/products` | público | Lista solo `isActive=true`, orden `createdAt desc`. Filtros opcionales `categoryId`, `productType`, `page`, `limit`. Responde `{success, data:[...], pagination:{page,limit,total,totalPages}}`. |
| GET | `/products/{id}` | público | 404 `NOT_FOUND` "Producto no encontrado" si no existe o está inactivo. |
| POST | `/products` | ADMIN | 201, mensaje "Producto creado". |
| PUT | `/products/{id}` | ADMIN | Actualización parcial, mensaje "Producto actualizado". |
| PATCH | `/products/{id}/stock` | ADMIN | Body `{stock}`, mensaje "Stock actualizado". |
| DELETE | `/products/{id}` | ADMIN | Soft delete (`isActive=false`), mensaje "Producto eliminado", sin `data`. |

### Categorías (`/categories`)

| Método | Ruta | Acceso | Comportamiento |
|---|---|---|---|
| GET | `/categories` | público | Orden por `name asc`; cada categoría incluye `products:[{id}]` solo de productos activos. |
| POST | `/categories` | ADMIN | 201, "Categoría creada". Slug generado del nombre; 409 `CONFLICT` "La categoría ya existe". |
| PUT | `/categories/{id}` | ADMIN | "Categoría actualizada". 404 "Categoría no encontrada"; 409 "Ya existe una categoría con ese nombre". |

El slug se genera con la misma regla que Express: minúsculas, normalización NFD sin
diacríticos, todo lo que no sea `[a-z0-9]` pasa a `-`, sin guiones en los extremos.

## Arquitectura

Paquete `com.alfredontdev.coffeevibes.catalog` con `controller`, `service`, `repository`,
`entity`, `dto` y `mapper`.

- **Entidades:** `Category`, `Product`, `ProductSize`, `ProductModifier`. Los nombres de
  tabla y columna replican Prisma, que los crea entre comillas y en camelCase
  (`"Product"`, `"categoryId"`). `Size` es un enum nativo de Postgres
  (`@JdbcTypeCode(SqlTypes.NAMED_ENUM)`). `createdAt` y `updatedAt` los asigna Hibernate
  (callbacks `@PrePersist` y `@PreUpdate`, en UTC y truncados a milisegundos para coincidir
  con `TIMESTAMP(3)`) porque Prisma maneja `updatedAt` del lado del cliente y la base no
  tiene default. Montos como `BigDecimal` con
  `@Column(precision=10, scale=2)`.
- **DTOs (records):** requests `CreateProductRequest` y `UpdateProductRequest` (solo los 8
  campos que envía el frontend: `name`, `description`, `imageUrl`, `categoryId`,
  `productType`, `hasSizes`, `basePrice`, `stock`), `StockRequest`, `CategoryRequest`;
  responses `ProductResponse`, `CategoryResponse`, `ProductPage` (más el envelope compartido
  `ApiResponse`). Las entidades nunca se
  serializan. `sizes` y `modifiers` son solo lectura: se gestionan por seed, como hoy en
  la práctica.
- **Mapeo:** manual (clase `mapper`), sin MapStruct (YAGNI).
- **Capas:** controller delgado → service (`@Transactional`, devuelve DTOs) → repository
  Spring Data. `spring.jpa.open-in-view=false`. `sizes` y `modifiers` se cargan con
  `@BatchSize` para evitar N+1 sin paginar en memoria (un `JOIN FETCH` de colecciones con
  paginación obliga a Hibernate a paginar en memoria).
- **Seguridad:** `SecurityConfig` permite `GET /products/**` y `GET /categories/**`. Los
  rutas de escritura se autorizan en la cadena de filtros (matchers por verbo en
  `SecurityConfig`, para responder 403 antes de validar body o id, como Express) y además
  con `@PreAuthorize("hasRole('ADMIN')")` como defensa en profundidad (el filtro JWT ya
  emite la autoridad `ROLE_<role>`). Express autorizaba "OWNER" y "ADMIN", pero el enum `Role`
  solo tiene `CUSTOMER` y `ADMIN`, así que en la práctica solo ADMIN funciona.

## Contrato y decisiones de paridad

- **Decimales como string** en el JSON (`basePrice`, `price`, `extraPrice`): el frontend
  los tipa como `string`. Se fuerza con `@JsonFormat(shape = STRING)` en los DTOs.
- **Fechas** (`createdAt`, `updatedAt`): `Instant` en ISO UTC, con
  `hibernate.jdbc.time_zone=UTC`.
- **Forma de la respuesta de producto:** `id, name, description, imageUrl, categoryId,
  productType, hasSizes, basePrice, stock, isActive, createdAt, updatedAt` y, en
  lecturas, create y update, `category{id,name,slug}`, `sizes[{id,productId,size,price}]`,
  `modifiers[{id,productId,name,extraPrice}]`. `PATCH /stock` y `DELETE` devuelven el
  producto plano, sin relaciones (como Express, que no hace `include` ahí): `category`,
  `sizes` y `modifiers` se omiten del JSON cuando no se cargaron. Los campos escalares
  nulos (`description`, `imageUrl`) se serializan como `null`, igual que Prisma.
- **Paginación:** `page < 1` pasa a 1 y `limit < 1` pasa a 20. Tope `limit` = 100
  (desviación mínima: Express no tiene tope).
- **Soft delete:** `PUT`, `PATCH` y `DELETE` solo exigen que el producto exista, sin
  mirar `isActive` (igual que Express).
- **Desviación mínima:** `categoryId` inexistente en `POST` o `PUT` responde 404
  `NOT_FOUND` "Categoría no encontrada". Express respondía 500 por la clave foránea.
- **Validación (mensajes literales de Express):**
  - `name`: "Nombre requerido" (create) / "Nombre no puede estar vacío" (update).
  - `categoryId`: "Categoría requerida".
  - `productType`: "Tipo de producto requerido" (texto libre, sin enum).
  - `basePrice`: "Precio base requerido" (create) / "Precio debe ser decimal" (update).
  - `stock`: "Stock debe ser entero >= 0".
  - `:id` no numérico: 400 `VALIDATION_ERROR` mediante el handler de type mismatch
    existente.
- **Errores** con el envelope estándar del módulo `shared`.

## Testing

Tres capas, requieren Docker.

- **Soporte:** `PostgresTestContainerConfig` aplica, en orden cronológico, las migraciones
  SQL de Prisma (`app/legacy-backend-express/prisma/migrations/*/migration.sql`) al
  contenedor, y todos los tests corren con `ddl-auto=validate`. Así un nombre de
  columna o un tipo de enum que no coincida con el esquema real hace fallar el test.
- **Unit:** `CategoryService` y `ProductService` con Mockito (slug, conflictos, 404,
  soft delete, paginación).
- **Integración:** `@DataJpaTest` (`@AutoConfigureTestDatabase(replace = NONE)`) sobre los
  repositorios contra el esquema real: filtros, orden, conteo y mapeo del enum `Size`.
- **E2E:** `@SpringBootTest` + MockMvc con tokens ADMIN, CUSTOMER y anónimo: matriz de
  acceso por endpoint, forma exacta del JSON (decimales string, fechas, escalares nulos como `null`,
  relaciones omitidas en PATCH/DELETE), validaciones y envelope de errores.

## Concurrencia y errores

- **Colisiones de unicidad:** si dos peticiones crean o renombran categorías con el mismo slug a la vez, la
  segunda pierde la carrera contra el índice único. `CategoryService` usa `saveAndFlush` y convierte
  `DataIntegrityViolationException` en `ConflictException` (409) con el mismo mensaje del pre-chequeo, que se
  conserva como camino rápido. Además, `GlobalExceptionHandler` mapea cualquier
  `DataIntegrityViolationException` restante a 409 `CONFLICT` con mensaje genérico, sin filtrar nombres de
  restricciones ni tablas.
- **Escrituras de producto:** `PUT`, `PATCH .../stock` y `DELETE` leen el producto con
  `SELECT ... FOR UPDATE` (`findForUpdateById`, bloqueo pesimista de escritura, sin join fetch). Hibernate
  actualiza todas las columnas, así que sin el bloqueo dos escrituras simultáneas se pisarían con valores
  viejos. Las lecturas (`GET`) no bloquean.
- **Stock:** `PATCH .../stock` fija un valor absoluto; gana la última escritura por diseño. El decremento
  atómico al vender corresponde a la etapa `orders`.
- **Errores de Spring MVC:** todas las excepciones del framework que traen su propio estado HTTP (406, 400 por
  cabecera o parte faltante, 503 por timeout asíncrono, etc.) conservan ese estado con el envelope estándar;
  ninguna cae al 500 genérico. Las respuestas del framework fuerzan `Content-Type: application/json` para poder
  escribir el cuerpo aunque el cliente envíe `Accept: application/xml`.

## Tareas previstas del plan (aprox.)

1. Infra de tests con el esquema Prisma.
2. Entidades y repositorios con tests de integración.
3. Categorías: DTOs, service, controller.
4. Productos de lectura y paginación.
5. Productos de escritura (`POST`, `PUT`, `PATCH`, `DELETE`).
6. Seguridad (matchers públicos y `@PreAuthorize`), matriz de roles y contrato JSON en e2e.
7. Actualizar `CLAUDE.md` (etapa 2 lista).

## Fuera de alcance

Alta o edición de `sizes` y `modifiers` por API; enum de `productType`; cualquier cambio
de esquema (lo gestiona Prisma); endpoints de otros módulos.
