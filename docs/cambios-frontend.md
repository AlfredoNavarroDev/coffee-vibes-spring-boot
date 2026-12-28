# Cambios del frontend para el backend Spring

Cambios que necesitaba el frontend (`app/frontend`) para funcionar bien contra el backend Spring Boot. Los 17 se aplicaron en la versión `0.2.0`; quedan las comprobaciones del final: nada se ha probado todavía en un navegador.

**Última revisión:** 2026-12-27, tras adaptar el frontend (`0.2.0`).

Las rutas son relativas a `app/frontend/src`. La columna "Resuelto" indica el commit.

## Necesarios

Sin estos cambios algo se ve mal o muestra un dato incorrecto.

| # | Qué pasa | Dónde | Cambio | Resuelto |
|---|---|---|---|---|
| 1 | `CANCELLED` es un estado nuevo que el frontend no conoce: la etiqueta sale vacía | `types/index.ts`, `lib/order-status.ts` | Añadir `CANCELLED` a `OrderStatus`, `ORDER_STATUS_LABEL` ("Cancelado") y `ORDER_STATUS_STYLE`, sin meterlo en `ORDER_STATUS_FLOW` | `4ab3382` |
| 2 | "Ingresos confirmados" sumaría los pedidos cancelados, porque cuenta todo lo que no sea `PENDING` | `components/admin/admin-dashboard.tsx` | Excluir también `CANCELLED` | `4ab3382` |
| 3 | La línea de progreso de un pedido cancelado sale con todos los pasos sin marcar | `components/store/order-timeline.tsx` | Mostrar un aviso de "Pedido cancelado" en lugar de la línea | `4ab3382` |
| 4 | El panel ofrece saltar de `PENDING` a `PREPARING`, `READY` o `DELIVERED`, y el backend responde 400 | `lib/order-status.ts` (`availableNextStatuses`) | Desde `PENDING` ofrecer solo `PAID` | `4ab3382` |
| 5 | No hay botón para cancelar ni filtro de cancelados | `components/admin/admin-order-detail.tsx`, `components/admin/admin-orders-list.tsx` | Botón "Cancelar pedido" (con confirmación) en `PENDING` y `PAID`, y filtro "Cancelado". En `PAID`, avisar de que cancelar no reembolsa: hay que hacerlo a mano en Mercado Pago | `4ab3382` |
| 17 | Un pedido pagado y cancelado sigue mostrando su pago como "Aprobado" en el detalle del cliente: cancelar no cambia el pago ni reembolsa | `components/store/order-detail-view.tsx` | En pedidos `CANCELLED` con pago aprobado, no mostrarlo como un cobro vigente e indicar que el reembolso se gestiona aparte | `4ab3382` |

## Recomendados

| # | Qué pasa | Dónde | Cambio | Resuelto |
|---|---|---|---|---|
| 6 | El stock se valida por línea del carrito, pero el backend suma todas las líneas del mismo producto: se puede armar un carrito que falle al confirmar (`INSUFFICIENT_STOCK`) | `store/cart.store.ts` | Limitar la cantidad por producto, no por línea | `34ef4dd` |
| 7 | El carrito se guarda en el navegador. Si un producto, tamaño o modificador se desactiva, el pedido falla y el usuario debe adivinar qué línea quitar | `components/store/checkout-view.tsx` | Mostrar el mensaje del error junto al carrito y permitir quitar la línea | `2fb1e3f` |
| 8 | Un producto marcado con tamaños pero sin ninguno cargado se puede añadir al carrito y el pedido responde 400 | `components/store/product-detail.tsx` | Mostrarlo como no disponible | `34ef4dd` |
| 9 | Si falla el paso de pago después de crear el pedido, cada reintento crea otro pedido y reserva más stock | `components/store/checkout-view.tsx` | Tras crear el pedido, vaciar el carrito y llevar a su detalle aunque falle la preferencia | `2fb1e3f` |
| 10 | El rol `OWNER` ya no existe | `types/index.ts`, `app/admin/layout.tsx`, `store/auth.store.ts`, `components/admin/admin-users-view.tsx`, `components/store/profile-view.tsx` | Quitar `OWNER` | `ca7e9f2` |
| 11 | La referencia de una dirección no se puede borrar: el formulario omite el campo vacío (ya pasaba con Express) | `components/store/address-form.tsx` | Enviar `""` al editar | `ede4911` (sin uso todavía, ver abajo) |
| 12 | El detalle de un pedido pendiente llama a `verify` cada 5 segundos sin límite, y cada llamada con preferencia consulta a Mercado Pago | `components/store/order-detail-view.tsx` | Consultar con menos frecuencia y parar tras unos minutos | `5f062ab`, `e8ed3f2` |
| 13 | El checkout abre Mercado Pago con `window.open` después de un `await`, y el navegador puede bloquearlo | `components/store/checkout-view.tsx` | Redirigir la pestaña actual o abrir la ventana antes del `await` | `2fb1e3f` |
| 14 | Superar el límite de `/auth/*` responde 429 "Demasiados intentos, espera un momento". Hoy sale como un aviso de error más | `components/auth/login-form.tsx`, `components/auth/register-form.tsx` | Comprobar que el mensaje se muestra y desactivar el botón unos segundos | `ede4911` |
| 15 | "Pagar ahora" con un cobro en revisión responde 400 "Tu pago está en revisión" y hoy sale como error | `components/store/order-detail-view.tsx` | Mostrarlo como información y ocultar o desactivar "Pagar ahora" | `5f062ab`, `e8ed3f2` |
| 16 | El carrito puede superar los límites del pedido (20 líneas, 100 unidades por línea, 20 modificadores). El backend responde "Datos inválidos" y el motivo va en `details`, que no se muestra | `store/cart.store.ts`, `components/store/checkout-view.tsx` | Aplicar los límites en el carrito y mostrar el mensaje de `details` | `34ef4dd`, `2fb1e3f` |

El cambio 11 no tiene camino en la interfaz: ninguna pantalla pasa una dirección existente a `AddressForm`, así que hoy no se puede editar una dirección. El formulario queda listo para cuando exista esa pantalla.

## Al probar contra Spring

Comprobaciones pendientes.

- **Borrar `cv_token` y `cv_cart` del navegador** al cambiar de backend: la base es nueva y los ids se reasignan.
- **Recorrido en el navegador:** login, límites del carrito (6, 8, 16), error del pedido en el checkout (7), cancelar desde el panel (1 a 5), pedido cancelado en la vista del cliente (3, 17) y 429 en login y registro (14).
- **Checkout (9 y 13):** Mercado Pago se abre ahora en la misma pestaña. Comprobar la ida y la vuelta, incluido el botón "Atrás".
- **Login con Google:** el backend nunca ha verificado un token real.
- **Pagos:** hacer un pago completo en sandbox, incluido un cobro en revisión (12, 15). `verify` responde `APPROVED` para un pedido ya pagado, y un pedido sin pagar pasa a `CANCELLED` a los 75 minutos (hasta 5 más por la frecuencia de la tarea).
