# Cambios pendientes en el frontend

El frontend (`app/frontend`) no se modifica durante la migración. Aquí se anota lo que habrá que cambiar para que funcione bien contra el backend Spring Boot. Se actualiza al cerrar cada módulo.

**Última revisión:** 2026-12-26, al aprobar el diseño de `orders`.

Las rutas son relativas a `app/frontend/src`. Al aplicar cambios, sube la versión en `package.json` y su lockfile (hoy `0.1.0`).

## Necesarios

Sin estos cambios algo se ve mal o muestra un dato incorrecto. Los cinco dependen de que `orders` esté implementado.

| # | Qué pasa | Dónde | Cambio |
|---|---|---|---|
| 1 | `CANCELLED` es un estado nuevo que el frontend no conoce: la etiqueta sale vacía | `types/index.ts`, `lib/order-status.ts` | Añadir `CANCELLED` a `OrderStatus`, `ORDER_STATUS_LABEL` ("Cancelado") y `ORDER_STATUS_STYLE`, sin meterlo en `ORDER_STATUS_FLOW` |
| 2 | "Ingresos confirmados" sumaría los pedidos cancelados, porque cuenta todo lo que no sea `PENDING` | `components/admin/admin-dashboard.tsx` | Excluir también `CANCELLED` |
| 3 | La línea de progreso de un pedido cancelado sale con todos los pasos sin marcar | `components/store/order-timeline.tsx` | Mostrar un aviso de "Pedido cancelado" en lugar de la línea |
| 4 | El panel ofrece saltar de `PENDING` a `PREPARING`, `READY` o `DELIVERED`, y el backend responde 400 | `lib/order-status.ts` (`availableNextStatuses`) | Desde `PENDING` ofrecer solo `PAID` |
| 5 | No hay botón para cancelar ni filtro de cancelados | `components/admin/admin-order-detail.tsx`, `components/admin/admin-orders-list.tsx` | Botón "Cancelar pedido" (con confirmación) solo en `PENDING`, y filtro "Cancelado" |

## Recomendados

| # | Qué pasa | Dónde | Cambio |
|---|---|---|---|
| 6 | El stock se valida por línea del carrito, pero el backend suma todas las líneas del mismo producto: se puede armar un carrito que falle al confirmar (`INSUFFICIENT_STOCK`) | `store/cart.store.ts` | Limitar la cantidad por producto, no por línea |
| 7 | El carrito se guarda en el navegador. Si un producto, tamaño o modificador se desactiva, el pedido falla y el usuario debe adivinar qué línea quitar | `components/store/checkout-view.tsx` | Mostrar el mensaje del error junto al carrito y permitir quitar la línea |
| 8 | Un producto marcado con tamaños pero sin ninguno cargado se puede añadir al carrito y el pedido responde 400 | `components/store/product-detail.tsx` | Mostrarlo como no disponible |
| 9 | Si falla el paso de pago después de crear el pedido, cada reintento crea otro pedido y reserva más stock | `components/store/checkout-view.tsx` | Tras crear el pedido, vaciar el carrito y llevar a su detalle aunque falle la preferencia |
| 10 | El rol `OWNER` ya no existe | `types/index.ts`, `app/admin/layout.tsx`, `store/auth.store.ts`, `components/admin/admin-users-view.tsx`, `components/store/profile-view.tsx` | Quitar `OWNER` |
| 11 | La referencia de una dirección no se puede borrar: el formulario omite el campo vacío (ya pasaba con Express) | `components/store/address-form.tsx` | Enviar `""` al editar |

## Al probar contra Spring

No son cambios de código; hay que comprobarlos.

- **Borrar `cv_token` y `cv_cart` del navegador** al cambiar de backend: la base es nueva y los ids se reasignan.
- **Login con Google:** el backend nunca ha verificado un token real.
- **Pagos:** hasta que exista el módulo `payments`, "Pagar con Mercado Pago" crea el pedido y después muestra un error.
- **`.env.local.example`** todavía menciona Express en un comentario.
