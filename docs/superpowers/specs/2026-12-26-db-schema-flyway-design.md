# Esquema propio con Flyway — Diseño

**Fecha:** 2026-12-26
**Estado:** Aprobado e implementado

## Propósito

El backend Spring Boot pasa a ser el dueño del esquema de la base de datos y lo crea con Flyway, ya con las mejoras de `docs/auditoria-base-de-datos.md`. La base empieza vacía: no hay datos que conservar ni migrar.

Este diseño reemplaza la decisión del spec de migración y de `CLAUDE.md` de "sin Flyway, el esquema es de Prisma". Express deja de ser compatible con la base y queda solo como referencia de contrato. `app/legacy-backend-express` y `app/frontend` no se modifican.

## Flyway

- Dependencias: `spring-boot-starter-flyway` y `flyway-database-postgresql`.
- `spring.jpa.hibernate.ddl-auto` sigue en `validate`.
- Ubicaciones: `db/migration` (esquema) y `db/seed` (datos de ejemplo). La aplicación usa las dos.
- `baseline-on-migrate` queda desactivado: contra una base con tablas y sin historial de Flyway (la de Prisma), el arranque falla sin modificarla.
- Los identificadores conservan los nombres de Prisma (`"User"`, `"basePrice"`), así que las entidades y la consulta nativa de usuarios casi no cambian. Se descartó pasar a `snake_case`: toca todas las entidades sin beneficio.

## V1: esquema

`db/migration/V1__schema.sql`.

### Tipos

- Claves primarias y foráneas enteras (`SERIAL` / `INTEGER`).
- Montos `DECIMAL(10,2)`.
- Fechas `timestamptz(3)` con `DEFAULT now()`. `createdAt` en todas las tablas salvo `ProductType`; `updatedAt` donde ya existe en Prisma.
- Enums nativos: `Role`, `Size`, `DeliveryType`, `OrderStatus` (con `CANCELLED`), `PaymentStatus`.
- `ProductType(code text primary key)`, con las filas `grano`, `molido`, `bebida` y `accesorio` insertadas en V1 porque son datos de referencia. `Product.productType` la referencia. Se prefirió a un enum: el campo sigue siendo `String` y el filtro del catálogo no cambia.

### Cambios respecto a Prisma

| Tabla | Cambio |
|---|---|
| `Order` | `deliveryStreet`, `deliveryCity`, `deliveryReference` |
| `OrderItem` | `productName` obligatorio, `size` (copia del tamaño) |
| `OrderItemModifier` | `modifierName` obligatorio |
| `Payment` | 1:N con `Order` (se quita el único de `orderId`); `mpPaymentId` sigue único |
| `ProductModifier` | `isActive` (por defecto `true`); único `(productId, name)` |
| `Address` | único `(id, userId)`, para la clave foránea compuesta |

`Order` referencia la dirección con `(addressId, userId) -> Address(id, userId)` y `ON DELETE SET NULL ("addressId")`, así la base impide usar la dirección de otro usuario. El resto de reglas de borrado queda como en Prisma.

No se agrega un único de "un solo pago aprobado por pedido": si Mercado Pago cobrara dos veces, el segundo cobro tiene que poder registrarse.

### Restricciones

- Montos (`basePrice`, `price`, `extraPrice`, `unitPrice`, `totalPrice`, `subtotal`, `deliveryFee`, `total`, `amount`) y `stock` no negativos.
- `quantity > 0`.
- `total = subtotal + "deliveryFee"`.
- Textos obligatorios con al menos un carácter que no sea espacio: email, nombre y slug de categoría, nombre de producto, de modificador y los copiados, calle y ciudad.
- `OrderItem`: si hay `productSizeId`, hay `size`.
- `Order` `DELIVERY`: `deliveryStreet` y `deliveryCity` obligatorios. `Order` `LOCAL`: `addressId` y las tres columnas copiadas en `NULL`.

### Únicos e índices

- Email único sobre `lower(email)` (reemplaza al único sobre `email`).
- Una dirección default por usuario: único `("userId") WHERE "isDefault"`.
- Índice en cada clave foránea que no quede cubierta como primera columna de un único: `Address.userId`, `Product.categoryId`, `Product.productType`, `Order.userId`, `Order.addressId`, `OrderItem.orderId`, `OrderItem.productId`, `OrderItem.productSizeId`, `OrderItemModifier.orderItemId`, `OrderItemModifier.modifierId`, `Payment.orderId`.
  El índice parcial de dirección default no cubre `Address.userId`, por eso se indexa aparte.

## V2: catálogo de ejemplo

`db/seed/V2__sample_catalog.sql`: las cinco categorías, los diez productos, sus tamaños y modificadores de `prisma/seed.js`. Sin usuarios, contraseñas, direcciones ni pedidos. No fija ids: resuelve las relaciones por slug y nombre para no desfasar las secuencias.

## Primer administrador

Un `ApplicationRunner` del módulo `users`, con propiedades `app.admin.*` tomadas de `ADMIN_EMAIL`, `ADMIN_PASSWORD` y `ADMIN_NAME` (opcional, por defecto `Admin`).

| Situación | Resultado |
|---|---|
| Ninguna de las dos variables obligatorias | No hace nada |
| Solo una, o contraseña de menos de 8 caracteres | El arranque falla |
| `ADMIN_EMAIL` sin el formato que exige el login (dominio con punto) | El arranque falla sin mostrar el valor |
| Ya existe algún `ADMIN` | No hace nada |
| El email pertenece a un cliente | No lo promueve; registra un `warn` |
| Resto | Crea el administrador con el `PasswordEncoder` (BCrypt) |

No se promueve un email existente porque el registro no verifica emails: cualquiera pudo registrarlo antes. La contraseña nunca se escribe en el log. Tras el primer arranque conviene quitar las variables.

## Cambios en el código

- Entidades: `LocalDateTime` pasa a `Instant` (`User`, `Product`); `createdAt` en `Category`; `isActive` en `ProductModifier`. El JSON de las respuestas no cambia.
- `UserRepository`: la búsqueda por email usa `lower(u.email) = lower(:email)`, que aprovecha el índice. Sin esto, el login con Google chocaría contra el índice único cuando difieran las mayúsculas. El email se guarda como se escribió.
- `ProductMapper` omite los modificadores inactivos.
- `ProductService` rechaza un `productType` que no exista y `CategoryService` un nombre cuyo slug quede vacío. Se validan antes de escribir: si no, la restricción saldría como un 409 engañoso.
- `CreateProductRequest` y `UpdateProductRequest` rechazan `basePrice` negativo.
- Como esos rechazos necesitan un 400 desde el service, se agrega `BadRequestException` en `shared/error` (ya hay dos usos).
- No se crean entidades de `Address`, `Order` ni `Payment`: llegan con sus etapas.

## Contrato de la API

### Cambia en esta rama

| Caso | Antes | Después |
|---|---|---|
| Registrar `A@x.com` existiendo `a@x.com` | crea otra cuenta | 409 `CONFLICT` |
| Login con distintas mayúsculas en el email | 401 | 200 |
| `productType` fuera de los cuatro valores | se acepta | 400 `VALIDATION_ERROR` |
| `basePrice` negativo | se acepta | 400 `VALIDATION_ERROR` |
| Nombre de categoría sin letras ni números | se acepta | 400 `VALIDATION_ERROR` |
| Modificador inactivo (`isActive = false`) | no existía | no aparece en las respuestas de productos |

El filtro `?productType=` con un valor desconocido sigue devolviendo una lista vacía. Los 400 usan `details` con el campo afectado.

### Queda para `orders` y `payments`

- `CANCELLED` existe en la base, pero la API no lo asigna ni lo acepta: el frontend no conoce ese estado. Activarlo es una decisión pendiente.
- Aunque haya varios pagos, la API devuelve un solo `payment`: el aprobado o, si no hay, el más reciente.
- `address`, `product.name`, `productSize` y `modifier.name` conservan su forma, pero se llenan desde las copias del pedido.

## Tests

- `PostgresTestContainerConfig` deja de cargar las migraciones de Prisma; levanta un PostgreSQL vacío y Flyway lo migra.
- Los tests usan solo `db/migration` (override en `src/test/resources/config/application.yml`), porque esperan un catálogo vacío. Un test aparte activa `db/seed` y comprueba V2.
- `PrismaSchemaTest` se reemplaza por tests de esquema: cada restricción y único rechaza el dato inválido correspondiente, y borrar una dirección deja el pedido con su copia.
- Unitarios y e2e para las validaciones nuevas, la búsqueda de email y el administrador inicial.
- TDD: cada cambio empieza por su test en rojo.

## Documentación y versión

- Actualizar `CLAUDE.md`, el spec de migración, `README.md`, `.env` de ejemplo si existe y `docs/pendientes.md`.
- En `pendientes.md`, registrar lo que deben hacer `addresses`, `orders` y `payments`, incluidos los errores de lógica de la sección 1 de la auditoría.
- Guía en el README para una Neon vacía: `DB_URL`, `DB_USER`, `DB_PASSWORD` y conexión directa (host sin `-pooler`), porque Flyway toma un bloqueo de sesión que el pooler en modo transacción no garantiza.
- Versión `2.0.0-alpha.2.1` en `pom.xml` y `OpenApiConfig.java`.

## Fuera de alcance

- Conectarse a Neon o borrar bases: todo se prueba con Testcontainers.
- Módulos `addresses`, `orders` y `payments`.
- Despliegue a producción.
