# Módulo payments — Diseño

**Fecha:** 2026-12-26
**Estado:** Aprobado e implementado
**Versión:** `3.0.0-beta.1`, actualizado en `3.0.0-beta.1.1` (cobro en revisión y vencimiento)

## Propósito

Migrar los pagos con Mercado Pago de Express a Spring Boot manteniendo el contrato, y corregir los errores de la sección 1 de `docs/auditoria-base-de-datos.md` que corresponden a pagos. No requiere migraciones de Flyway: V1 ya tiene la tabla `Payment` 1:N, con `mpPaymentId` único.

## Endpoints

| Endpoint | Quién | Respuesta |
|---|---|---|
| `POST /payments/create-preference` | dueño del pedido | 200 `{preferenceId, initPoint, sandboxInitPoint}`, "Preferencia de pago creada" |
| `GET /payments/{orderId}` | dueño del pedido | 200 con el pago |
| `POST /payments/verify/{orderId}` | dueño del pedido | 200, ver "Verificación" |
| `POST /payments/webhook` | público, con firma | 200 `{"success":true}` |

Como en Express, un `ADMIN` que no es el dueño recibe 403.

### Errores

| Caso | Status y `code` | Mensaje |
|---|---|---|
| `orderId` ausente o no entero al crear la preferencia | 400 `VALIDATION_ERROR` | "ID de pedido requerido" |
| `orderId` no numérico en la ruta | 400 `VALIDATION_ERROR` | "ID de pedido invalido" |
| Pedido inexistente | 404 `NOT_FOUND` | "Pedido no encontrado" |
| Pagar un pedido ajeno | 403 `FORBIDDEN` | "No tienes permiso para pagar este pedido" |
| Ver o verificar un pago ajeno | 403 `FORBIDDEN` | "No tienes permiso para ver este pago" |
| Pedido que no está en `PENDING` | 400 `INVALID_STATUS` | "El pedido no esta pendiente de pago" |
| Crear la preferencia con un cobro en revisión guardado | 400 `INVALID_STATUS` | "Tu pago está en revisión" |
| Pedido `PENDING` que ya venció | 400 `INVALID_STATUS` | "El pedido venció, vuelve a crearlo" |
| Fallo de Mercado Pago al crear la preferencia | 500 `PAYMENT_ERROR` | "Error al crear la preferencia de pago" |
| Sin pago registrado | 404 `NOT_FOUND` | "Pago no encontrado" |
| Verificar sin preferencia | 404 `NOT_FOUND` | "No hay una preferencia de pago para este pedido" |
| Fallo de Mercado Pago al verificar | 502 `MP_ERROR` | "Error al consultar Mercado Pago" |
| Webhook sin firma válida | 401 `UNAUTHORIZED` | "Firma inválida" |

El detalle del error de Mercado Pago se registra en el log y no se devuelve al cliente.

### Forma del pago

`id`, `orderId`, `mpPaymentId`, `mpPreferenceId`, `status`, `amount` (cadena con dos decimales), `createdAt`, `updatedAt`.

Los endpoints de `orders` devuelven el mismo objeto en `payment`, o `null`, salvo `PATCH /orders/{id}/status`, que omite el campo. Cuando hay varias filas se devuelve la aprobada (la más antigua si hay dos) y, si no hay ninguna, la más reciente. El listado lee los pagos de todos los pedidos en una sola consulta.

## Preferencia

1. Comprobar dueño, estado `PENDING`, que no haya un cobro en revisión (fila `PENDING` con `mpPaymentId`) y vencimiento.
2. Llamar a Mercado Pago, fuera de la transacción:
   - una línea por línea del pedido, con el título `producto` o `producto - tamaño` (nombres copiados en el pedido), `unit_price` = `totalPrice / quantity` y moneda `PEN`;
   - una línea "Costo de envio" si `deliveryFee` > 0;
   - `external_reference` = id del pedido;
   - `back_urls` a `FRONTEND_URL/pedidos/{id}`;
   - expiración en `createdAt + ORDER_PAYMENT_TTL`;
   - tipos de pago excluidos `ticket` y `atm`;
   - sin `notification_url`.
3. En una transacción, bloquear el pedido, comprobar que siga en `PENDING` y sin cobro en revisión, y guardar la fila: se reutiliza la fila abierta (sin `mpPaymentId`) si existe; si no, se inserta.

`initPoint` es el de sandbox en desarrollo y el real en producción, como en Express.

Los medios offline se excluyen para que no llegue un cobro días después de vencido el pedido. Los identificadores `ticket` y `atm` no están confirmados para Perú; se comprueban con credenciales sandbox.

## Procesar un cobro una sola vez

El webhook, la verificación y el vencimiento pasan por el mismo método, que recibe el cobro leído de la API de Mercado Pago. Del webhook solo se usa el id.

1. La consulta a Mercado Pago se hace fuera de la transacción.
2. En una transacción, bloquear la fila del pedido (`OrderRepository.findForUpdateById`). Un cobro ajeno por fecha se ignora aquí (ver "Cobros anteriores al pedido").
3. Buscar la fila por `mpPaymentId`. Si no existe, ocupar la fila abierta o insertar otra.
4. El estado solo avanza: `PENDING` < `REJECTED` < `APPROVED` < `REFUNDED`. Un aviso repetido o atrasado no cambia nada.
5. Solo al pasar a `APPROVED` se actúa sobre el pedido.

| Estado en Mercado Pago | `PaymentStatus` |
|---|---|
| `approved` | `APPROVED` |
| `rejected`, `cancelled` | `REJECTED` |
| `refunded`, `charged_back` | `REFUNDED` |
| cualquier otro | `PENDING` |

### Cobros anteriores al pedido

`external_reference` es solo el id del pedido, la base empieza vacía (los ids vuelven a empezar en 1) y Express usó esos mismos ids en Mercado Pago. Por eso un cobro creado (`date_created`) más de 5 minutos antes del `createdAt` del pedido se ignora: no se guarda, no cambia el pedido, no cuenta en la respuesta de la verificación y no impide el vencimiento. Se registra un `warn` con el id del pedido y el del cobro. Los 5 minutos cubren la diferencia entre relojes. Un cobro sin fecha de creación no se ignora.

### Efecto sobre el pedido

| Al pasar a `APPROVED` | Acción |
|---|---|
| Pedido `PENDING`, importe igual a `total` y moneda `PEN` | pasa a `PAID` |
| Pedido `PENDING`, importe o moneda distintos | se guarda el pago, el pedido no cambia, `log.error` |
| Pedido cancelado o ya pagado | se guarda el pago, el pedido no cambia, `log.error` con los ids |

El reembolso de un cobro sobrante es manual, desde el panel de Mercado Pago. No hay reembolso automático porque un error de la aplicación movería dinero sin que nadie lo revise.

Un rechazo no repone stock ni cambia el pedido. Un reembolso o contracargo de un pedido pagado tampoco lo cambia y se registra en el log.

## Verificación

- Si el pedido ya no está en `PENDING`, no se consulta a Mercado Pago: responde `{status, alreadyProcessed: true}`. `status` es `APPROVED` si hay un pago aprobado y el pedido no está cancelado; si no, el estado del pedido. Express devolvía `PAID` y el frontend lo mostraba como pago rechazado.
- Si no hay ninguna fila de pago: 404.
- Se buscan los cobros del pedido por `external_reference` y se procesan todos. Express solo miraba el último, y un rechazo posterior podía tapar un aprobado.
- Sin resultados, o solo cobros anteriores al pedido: `{status: "PENDING", message: "No se encontraron pagos en Mercado Pago"}`.
- Con resultados: `{status, orderStatus}` del cobro aprobado o, si no hay, del más reciente. `status` es el `PaymentStatus` y `orderStatus` el estado de Mercado Pago, como en Express.

## Webhook

Se leen `type` y `data.id` de la query. Express leía `data.id` como clave del cuerpo, que no existe en el formato actual, así que no procesaba los avisos.

### Autenticación

- Se valida `x-signature` (`ts`, `v1`): HMAC-SHA256 con `MP_WEBHOOK_SECRET` sobre `id:{data.id};request-id:{x-request-id};ts:{ts};`, con `data.id` en minúsculas y omitiendo las partes ausentes. La comparación es en tiempo constante.
- Con firma incorrecta o ausente, o sin secreto configurado, responde 401. No se comprueba la antigüedad de `ts`: repetir un aviso no tiene efecto.
- La firma no es la única defensa: el estado siempre sale de la API de Mercado Pago con el token propio.
- La URL del webhook se configura en el panel de Mercado Pago, no en la preferencia. Hay reportes de firmas que no validan cuando se usa `notification_url`. `BACKEND_URL` deja de usarse.

### Respuestas

200 cuando el aviso se procesa o se ignora (otro `type`, cobro inexistente, pedido desconocido). 502 si falla la consulta a Mercado Pago y 500 si falla la base, para que Mercado Pago reintente. Express respondía 200 siempre.

## Vencimiento de pedidos `PENDING`

- `ORDER_PAYMENT_TTL`, 60 minutos por defecto. Un número sin unidad son minutos; un valor vacío, cero o negativo detiene el arranque. La preferencia expira al cumplirse.
- Una tarea programada, cada 5 minutos, revisa los pedidos `PENDING` con más de `TTL + 15 min`.

| Situación del pedido | Acción |
|---|---|
| Sin filas de pago | se cancela |
| Con filas, Mercado Pago devuelve un cobro aprobado | se procesa el cobro |
| Con filas, hay un cobro en revisión | se deja |
| Con filas, sin cobros, o solo rechazados o reembolsados | se cancela |
| Con filas, falla la consulta | se deja para la siguiente pasada |

Antes de cancelar, la tarea vuelve a leer las filas de pago guardadas y deja el pedido si alguna está en `APPROVED`, o en `PENDING` con id de cobro de Mercado Pago: la búsqueda de Mercado Pago puede ir por detrás de un cobro que el webhook o la verificación ya guardaron. Esto prevalece sobre la tabla. Un pedido así retiene stock hasta que un administrador lo cancele.

La tarea solo cancela pedidos en `PENDING`, con `OrderService.expire`: bloquea el pedido, comprueba que siga en `PENDING` y sin cobro aprobado ni en revisión guardado, y repone el stock. No usa el cambio de estado del administrador, que también puede cancelar un pedido `PAID`. Un fallo en un pedido no detiene los demás.

El bloqueo del cobro en revisión no impide todos los cobros dobles: un checkout abierto antes sigue pudiendo pagarse.

La carrera entre un cobro que llega y la cancelación queda cubierta por el bloqueo y por la regla de cobro sobre un pedido cancelado.

## Mercado Pago y pruebas

La interfaz `PaymentGateway` tiene tres operaciones: crear preferencia, leer un cobro por id y buscar cobros por pedido. La implementación usa `com.mercadopago:sdk-java` 3.7.0, como pide el diseño de la migración. La aplicación arranca sin `MP_ACCESS_TOKEN`; las llamadas fallan con los errores de la tabla.

Los tests usan un gateway falso y nunca llaman a Mercado Pago:

- Unitarios: transiciones de estado del pago, reglas de aprobación, verificación, firma y vencimiento.
- `@DataJpaTest`: consultas de pagos y de pedidos vencidos.
- E2E: contrato de los cuatro endpoints, permisos, webhook firmado y repetido, `payment` en `orders`.
- Concurrencia: webhook y verificación del mismo cobro a la vez; aprobación contra cancelación.

El adaptador real queda sin probar contra Mercado Pago hasta usar credenciales sandbox. Se anota en `docs/pendientes.md`.

## Estructura y configuración

`payments/` con `controller`, `service`, `repository`, `entity`, `dto` y `gateway`.

| Variable | Uso |
|---|---|
| `MP_ACCESS_TOKEN` | API de Mercado Pago |
| `MP_WEBHOOK_SECRET` | nueva; firma del webhook |
| `ORDER_PAYMENT_TTL` | nueva; vencimiento, `60m` por defecto |
| `FRONTEND_URL` | `back_urls` |

`MP_PUBLIC_KEY` y `BACKEND_URL` no las usa el backend.

Al cerrar el módulo: versión `3.0.0-beta.1`, `README.md`, `.env.example`, `docs/pendientes.md` y `docs/cambios-frontend.md`.

## Fuera de alcance

- Reembolsos desde la aplicación.
- `Idempotency-Key` en `POST /orders`: el vencimiento libera el stock de los reintentos.
- Avisos por correo o panel de cobros sobrantes.
- Cambios en el frontend.
