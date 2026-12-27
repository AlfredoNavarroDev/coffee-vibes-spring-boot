# Módulo orders — Diseño

**Fecha:** 2026-12-26
**Estado:** Aprobado e implementado
**Versión:** `3.0.0-alpha.4`, actualizado en `3.0.0-beta.1.1` (cancelación de pedidos pagados y límites)

## Propósito

Migrar los pedidos de Express a Spring Boot manteniendo el contrato, y corregir los errores de la sección 1 de `docs/auditoria-base-de-datos.md` que corresponden a pedidos. No requiere migraciones de Flyway: V1 ya tiene las tablas, las copias y las restricciones.

## Endpoints

Todos requieren JWT.

| Endpoint | Quién | Respuesta |
|---|---|---|
| `GET /orders` | `CUSTOMER` ve los suyos, `ADMIN` todos | 200, ordenados del más nuevo al más antiguo (`createdAt`, `id`) |
| `GET /orders/{id}` | dueño o `ADMIN` | 200; 404 `NOT_FOUND` "Pedido no encontrado"; 403 `FORBIDDEN` "No tienes permiso para ver este pedido" |
| `POST /orders` | autenticado; el pedido es del usuario del token | 201 "Pedido creado exitosamente" |
| `PATCH /orders/{id}/status` | `ADMIN` | 200 "Estado del pedido actualizado" |

El `PATCH` se autoriza en la cadena de filtros, para que un no administrador reciba 403 antes de validar el cuerpo. Un id no numérico responde 400 con `details` "ID invalido".

## Formas de respuesta

Las mismas que devolvía Prisma. Los montos son cadenas con dos decimales.

- **Listado y detalle:** el pedido, más `user {id, name, email}`, `address`, `items` y `payment`.
- **Creación:** el pedido, `items` y `payment`; sin `user` ni `address`.
- **Cambio de estado:** solo los campos del pedido (`id`, `userId`, `addressId`, `deliveryType`, `status`, `subtotal`, `deliveryFee`, `total`, `notes`, `createdAt`, `updatedAt`).
- **`items`:** `id`, `orderId`, `productId`, `productSizeId`, `quantity`, `unitPrice`, `totalPrice`, `product`, `productSize`, `modifiers`.
- **`modifiers`:** `id`, `orderItemId`, `modifierId`, `extraPrice`, `modifier`.

`payment` es siempre `null` hasta la etapa `payments`, que creará la entidad. Las columnas `delivery*` no se exponen.

Los datos históricos salen de las copias:

| Campo | Origen |
|---|---|
| `address` | `null` en `LOCAL`. En `DELIVERY`: `id` = `addressId` (`null` si se borró), `userId` del pedido, `street`, `city` y `reference` copiados, `isDefault` = `false` |
| `product` | campos actuales del producto, sin relaciones, con `name` copiado |
| `productSize` | `null` sin tamaño. Si no: `id` = `productSizeId` (puede ser `null`), `productId`, `size` copiado, `price` = `unitPrice` |
| `modifier` | `id`, `productId`, `name` copiado, `extraPrice` de la línea |

## Crear un pedido

### Validación del cuerpo (400 `VALIDATION_ERROR` "Datos inválidos" con `details`)

| Campo | Regla | Mensaje |
|---|---|---|
| `deliveryType` | `DELIVERY` o `LOCAL` | "Tipo de entrega invalido" |
| `addressId` | entero, opcional | "Direccion invalida" |
| `notes` | texto, opcional; vacío se guarda como `null` | |
| `items` | al menos uno, sin elementos `null` | "Debe incluir al menos un producto" |
| `items` | 20 líneas como máximo | "Máximo 20 productos por pedido" |
| `items[].productId` | obligatorio | "Producto invalido" |
| `items[].productSizeId` | entero, opcional | |
| `items[].quantity` | obligatorio, mínimo 1 | "Cantidad debe ser mayor a 0" |
| `items[].quantity` | máximo 100 | "Cantidad máxima 100" |
| `items[].modifiers` | opcional; cada uno con `modifierId` | |
| `items[].modifiers` | 20 como máximo | "Máximo 20 modificadores por producto" |

Un valor de tipo JSON incorrecto (por ejemplo `"addressId": "abc"`) no llega a estas reglas: responde 400 `BAD_REQUEST` "Cuerpo de la petición inválido", como en los demás módulos. Un número decimal en un campo entero responde el mismo 400 `BAD_REQUEST` (no se trunca).

### Transacción

1. Bloquear la fila del usuario (`UserRepository.lockById`).
2. En `DELIVERY`, leer la dirección:
   - sin `addressId`: 400 "Direccion requerida para delivery";
   - no existe: 404 "Direccion no encontrada";
   - es de otro usuario: 403 "No tienes permiso para usar esta direccion".
   En `LOCAL`, `addressId` se ignora.
3. Validar cada línea:
   - producto inexistente o inactivo: 404 "Producto con id N no encontrado";
   - producto con `hasSizes` sin tamaño: 400 "Debe seleccionar un tamaño para X";
   - tamaño de otro producto, o enviado a un producto sin `hasSizes`: 400 "Tamaño invalido para X";
   - modificador de otro producto, inactivo o repetido en la línea: 400 "Modificador invalido para X".
4. Sumar las cantidades por producto y descontar en orden ascendente de id (evita deadlocks) con `UPDATE ... SET stock = stock - n WHERE id = ? AND isActive AND stock >= n`, actualizando `updatedAt`. Si no afecta filas: 400 `INSUFFICIENT_STOCK` "Stock insuficiente para X. Disponible: Y". Se revierte todo.
5. Calcular en el servidor: `unitPrice` = precio del tamaño o `basePrice`; `totalPrice` = (`unitPrice` + extras) × `quantity`; `deliveryFee` = 5.00 en `DELIVERY` y 0 en `LOCAL`.
6. Guardar el pedido en `PENDING` con la copia de dirección, nombres, tamaño y extras.

La respuesta muestra el stock ya descontado.

Los errores de los pasos 2 a 4 llevan `code` y `message` propios, sin `details`, porque el frontend muestra `message` al usuario.

## Stock y estados

- El stock se **reserva** al crear el pedido.
- Se **libera** solo al cancelarlo, sumando las cantidades por producto, también si el producto está inactivo.
- Cancelar un pedido `PAID` no reembolsa el cobro: el `ADMIN` lo hace a mano en Mercado Pago. Si consta un cobro aprobado, se registra un `warn` "Refund needed".
- La tarea de vencimiento usa `OrderService.expire`, que solo cancela un pedido `PENDING` sin cobro aprobado ni en revisión guardado.
- Un pago rechazado no repone stock. Es una regla para `payments`: así no se repone dos veces ni se paga un pedido sin stock reservado.

Transiciones válidas:

| Desde | Hacia |
|---|---|
| `PENDING` | `PAID`, `CANCELLED` |
| `PAID` | `PREPARING`, `READY`, `DELIVERED`, `CANCELLED` (solo `ADMIN`) |
| `PREPARING` | `READY`, `DELIVERED` |
| `READY` | `DELIVERED` |
| `DELIVERED`, `CANCELLED` | ninguno |

El `PATCH` acepta los cinco estados de Express más `CANCELLED`; otro valor responde 400 con `details` "Estado invalido". Las transiciones rechazadas responden 400 `VALIDATION_ERROR` con estos mensajes:

| Caso | Mensaje |
|---|---|
| Mismo estado o anterior | "No se puede retroceder a un estado anterior" |
| Desde `PENDING` a un estado posterior a `PAID` | "El pedido debe estar pagado antes de avanzar" |
| Cancelar un pedido que no está en `PENDING` ni en `PAID` | "Solo se puede cancelar un pedido pendiente o pagado" |
| Cambiar un pedido cancelado | "El pedido está cancelado" |

El cambio de estado bloquea la fila del pedido, para que dos cancelaciones simultáneas repongan el stock una sola vez.

## Estructura

`orders/` con `controller`, `service`, `repository`, `entity` y `dto`, como los demás módulos. Entidades `Order`, `OrderItem` y `OrderItemModifier`. Las colecciones usan `@BatchSize` para que el listado no dispare una consulta por fila.

## Tests

- Unitarios del servicio: precios, validaciones, propiedad de la dirección y transiciones.
- `@DataJpaTest`: descuento condicional de stock y lectura de pedidos con sus líneas.
- E2E: contrato de los cuatro endpoints, permisos, copias tras editar o borrar la dirección y el producto.
- Concurrencia: dos pedidos por la última unidad y dos cancelaciones del mismo pedido.
- Los tests de concurrencia de `catalog` dejan de usar `deleteAll()`.

## Fuera de alcance

- Vencimiento automático de pedidos `PENDING`: se difiere a `payments`, porque vencer un pedido con un cobro en curso dejaría dinero cobrado por un pedido cancelado.
- Paginación del listado: el panel calcula totales y filtros con la lista completa.
- Cancelación por el cliente y reembolsos.
- Cambios en el frontend: se registran en `docs/cambios-frontend.md`.

## Riesgo aceptado hasta `payments`

El checkout crea el pedido y después falla al pedir la preferencia de pago. Cada reintento crea otro pedido y reserva más stock.
