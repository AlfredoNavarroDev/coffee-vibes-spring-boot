# Auditoría de la base de datos

Fecha: 2026-12-26.

**Estado 2026-12-26:** las secciones 2, 3, 4 y los tipos se aplicaron en V1 sobre una base nueva; la sección 1 sigue en `pendientes.md`. Las consultas sobre Neon corresponden a la base antigua. La sección "Plan propuesto" queda superada: Flyway se adoptó antes de `2.0.0`, sobre una base vacía y sin baseline de Prisma.

## Alcance y método

- Revisado: `schema.prisma`, las migraciones de Prisma, los seeds y el acceso a datos de `users`, `catalog`, `orders` y `payments` en el backend Express.
- Comprobado en un PostgreSQL 16 desechable con las migraciones aplicadas: índices en claves foráneas, restricciones, tipos de fecha y las inserciones inválidas de la tabla "Integridad".
- **No revisado:** los datos reales de Neon ni su configuración (respaldos, roles, conexiones). Los errores de lógica se deducen de leer el código; no se reprodujeron ejecutando Express.

## Resumen

La estructura está bien normalizada, los montos usan `DECIMAL(10,2)` y todas las relaciones tienen clave foránea. Las debilidades son tres:

1. La base no valida nada más allá de claves y unicidad: no hay ninguna restricción `CHECK`.
2. El historial de pedidos depende de datos que pueden cambiar después.
3. La lógica de pedidos y pagos permite dejar stock y estados incorrectos.

## 1. Errores de lógica que afectan a los datos

No requieren cambiar el esquema. Conviene corregirlos al migrar `orders` y `payments`, aunque eso se aparte de la paridad con Express.

| Gravedad | Problema | Consecuencia | Corrección |
|---|---|---|---|
| Crítica | `createOrder` no comprueba que `addressId` sea del usuario, y el detalle del pedido devuelve la dirección | Un cliente puede leer direcciones ajenas probando IDs | Validar el dueño |
| Crítica | Con un pago rechazado, `verifyPayment` repone stock en cada llamada porque el pedido sigue `PENDING` | El propio cliente puede inflar el inventario repitiendo la petición; el webhook repetido hace lo mismo | Procesar cada pago una sola vez, dentro de una transacción |
| Alta | El stock se comprueba fuera de la transacción y se descuenta sin condición; dos líneas del mismo producto se validan por separado | Sobreventa y stock negativo | `UPDATE ... SET stock = stock - n WHERE stock >= n` |
| Alta | Tras un rechazo se repone el stock, pero el pedido se puede volver a pagar | Pedido pagado sin stock reservado | Definir cuándo se reserva y cuándo se libera |
| Alta | Un aviso `approved` pone el pedido en `PAID` sin mirar su estado actual | Un pedido `DELIVERED` puede retroceder a `PAID` | Cambiar solo desde `PENDING` |
| Media | Un administrador puede pasar de `PENDING` a `DELIVERED` | Pedidos entregados sin pago | Definir las transiciones válidas (decisión de negocio) |
| Media | Un producto con `hasSizes` se puede pedir sin tamaño y cobra `basePrice` | Precio distinto del esperado | Exigir el tamaño |
| Media | No hay cancelación ni vencimiento de pedidos `PENDING` | El stock queda retenido indefinidamente | Estado `CANCELLED` y vencimiento (requiere esquema) |

## 2. Historial y modelo

Requieren cambiar el esquema.

| Prioridad | Problema | Propuesta |
|---|---|---|
| Alta | `Order` solo guarda `addressId`: editar la dirección cambia pedidos pasados y borrarla los deja sin dirección | Copiar calle, ciudad y referencia en `Order` |
| Alta | Los precios se congelan en el pedido, los nombres no | Copiar el nombre del producto, el tamaño y el modificador |
| Alta | `Payment.orderId` es único: cada intento sobrescribe el anterior | Relación 1:N, una fila por intento |
| Media | `ProductModifier` no se puede desactivar ni es único por producto | `isActive` y `UNIQUE(productId, name)` |
| Baja | `productType` es texto libre | Enum o tabla |
| Baja | `Address`, `Category` y las líneas de pedido no tienen fecha de creación | Agregar `createdAt` |

## 3. Integridad

El PostgreSQL de prueba aceptó todo lo siguiente:

| Se aceptó | Restricción propuesta |
|---|---|
| `a@x.com` y `A@x.com` como dos usuarios | Índice único sobre `lower(email)` |
| Dos direcciones default del mismo usuario | `UNIQUE ("userId") WHERE "isDefault"` |
| `stock = -10`, `basePrice = -5` | `CHECK (... >= 0)` |
| `quantity = -3` | `CHECK (quantity > 0)` |
| `subtotal = -1` con `total = 999` | `CHECK (total = subtotal + "deliveryFee")` y montos no negativos |
| Calle y ciudad vacías | `CHECK` de texto no vacío |
| Pedido `DELIVERY` sin dirección | `CHECK` sobre la dirección copiada en `Order` |

Antes de agregar el índice único de dirección default hay que corregir el código: Express desmarca y crea sin transacción.

## 4. Rendimiento

PostgreSQL no indexa las claves foráneas automáticamente. Faltan índices en estas diez columnas:

- `Address.userId`
- `Product.categoryId`
- `ProductModifier.productId`
- `Order.userId`, `Order.addressId`
- `OrderItem.orderId`, `OrderItem.productId`, `OrderItem.productSizeId`
- `OrderItemModifier.orderItemId`, `OrderItemModifier.modifierId`

Con el volumen actual de un proyecto de portfolio el efecto será imperceptible, pero es el cambio más barato y seguro de la lista. Además, los listados de pedidos y usuarios no tienen paginación.

## 5. Seguridad y operación

- Los seeds crean un administrador con la contraseña `admin123`. Si alguno se ejecutó contra Neon, hay que cambiarla.
- `seed.js` usa el rol `OWNER`, que ya no existe, y por eso falla (ya está en `pendientes.md`).
- Las fechas son `timestamp` sin zona horaria. La convención es UTC, pero la base no la garantiza; `timestamptz` sí.

## Lo que no recomiendo cambiar

- Las claves primarias enteras. Si se quieren identificadores opacos, agregar `publicId` en `Order`.
- La normalización general, los tipos de dinero y el borrado lógico de productos.

## Plan propuesto

1. **Durante la migración:** corregir la sección 1 en las etapas `orders` y `payments`, con un test que reproduzca cada error.
2. **Después de `2.0.0`:** adoptar Flyway con un baseline del esquema de Prisma y aplicar, en este orden, índices, restricciones y copias de historial.

## Comprobaciones previas en Neon

Son solo de lectura. Cada consulta debería devolver cero filas; si no, hay que limpiar los datos antes de agregar la restricción.

```sql
SELECT lower(email), count(*) FROM "User" GROUP BY 1 HAVING count(*) > 1;
SELECT "userId", count(*) FROM "Address" WHERE "isDefault" GROUP BY 1 HAVING count(*) > 1;
SELECT id, stock, "basePrice" FROM "Product" WHERE stock < 0 OR "basePrice" < 0;
SELECT id, quantity FROM "OrderItem" WHERE quantity <= 0;
SELECT id FROM "Order" WHERE total <> subtotal + "deliveryFee" OR subtotal < 0 OR "deliveryFee" < 0;
SELECT id FROM "Order" WHERE "deliveryType" = 'DELIVERY' AND "addressId" IS NULL;
SELECT id FROM "Address" WHERE btrim(street) = '' OR btrim(city) = '';
SELECT o.id FROM "Order" o JOIN "Address" a ON a.id = o."addressId" WHERE a."userId" <> o."userId";
```

La última detecta pedidos creados con la dirección de otro usuario.

## Tipos de datos

Revisión columna por columna. La conclusión es que casi todos los tipos son correctos.

| Columnas | Tipo actual | Veredicto |
|---|---|---|
| Claves primarias y foráneas | `SERIAL` / `INTEGER` | Mantener. El límite (unos 2100 millones) queda muy lejos y cambiarlas obliga a migrar todas las relaciones, la API y el frontend |
| Identificador público de `Order` | no existe | Opcional: `publicId uuid` (UUIDv7) con índice único, para URL y Mercado Pago |
| Montos | `DECIMAL(10,2)` | Mantener. La moneda (PEN) queda implícita, aceptable con una sola |
| `stock`, `quantity` | `INTEGER` | Mantener y agregar `CHECK` |
| `createdAt`, `updatedAt` | `TIMESTAMP(3)` | Cambiar a `TIMESTAMPTZ(3)`, convirtiendo con `AT TIME ZONE 'UTC'`. En Spring las entidades pasan de `LocalDateTime` a `Instant`; la API ya entrega `Instant`, así que el JSON no cambia |
| `email` | `TEXT` | Mantener el tipo y agregar índice único sobre `lower(email)` |
| Otros textos | `TEXT` | Mantener. En PostgreSQL `VARCHAR(n)` no aporta rendimiento; los límites de longitud van en la validación o en un `CHECK` |
| `productType` | `TEXT` | Cambiar a enum o tabla. El seed usa `grano`, `molido`, `bebida` y `accesorio`; revisar antes los valores reales |
| Roles, estados, tamaños | enum nativo | Mantener. `OrderStatus` necesitará `CANCELLED` |

## Resultados en Neon (2026-12-26)

Reportadas dos consultas con filas.

### Usuario 15 con dos direcciones default

Confirma que la regla de una sola default no se cumple. La causa no está determinada: puede ser la creación sin transacción de Express, el seed o una edición manual. Para verlas:

```sql
SELECT id, street, city, "isDefault" FROM "Address" WHERE "userId" = 15 ORDER BY id;
```

Para conservar como default solo la más reciente (modifica datos):

```sql
UPDATE "Address" SET "isDefault" = false
WHERE "userId" = 15 AND "isDefault"
  AND id <> (SELECT max(id) FROM "Address" WHERE "userId" = 15 AND "isDefault");
```

### Pedidos 22, 23 y 24 de delivery sin dirección

Express exige `addressId` al crear un pedido de delivery, así que lo más probable es que la dirección se borrara después y la clave foránea dejara el campo en `NULL`. La dirección no se puede reconstruir desde las tablas actuales; solo desde un respaldo o el historial de Neon, si el periodo de retención todavía lo cubre.

No conviene borrar esos pedidos. La restricción de dirección obligatoria deberá admitir los registros antiguos (`NOT VALID` o una excepción explícita).
