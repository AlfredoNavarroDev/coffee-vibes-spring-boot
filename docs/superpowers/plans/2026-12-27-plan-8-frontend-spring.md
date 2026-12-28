# Adaptación del frontend a Spring Boot: plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Que el frontend Next.js funcione bien contra el backend Spring Boot antes de publicar `3.0.0`.

**Architecture:** Cambios puntuales sobre los componentes, el store del carrito y los tipos existentes. Sin dependencias ni capas nuevas.

**Tech Stack:** Next.js 16 (App Router), React 19, TypeScript, Zustand, Axios, sonner.

**Spec:** `docs/cambios-frontend.md` (ítems 1 a 17). El contrato de la API es el código de `app/backend`.

## Global Constraints

- No se modifica `app/backend`. Un bug del backend se reporta, no se corrige.
- Textos visibles en español. Los mensajes del backend se muestran tal cual.
- Sin dependencias nuevas. El frontend no tiene framework de tests y no se añade uno: cada tarea se verifica con `npm run lint` y `npm run build` en `app/frontend`, y el comportamiento se prueba en el navegador al final.
- Antes de tocar Next.js, consultar la documentación de la versión instalada en `node_modules/next/dist/docs/` si hay duda.
- Commits en Conventional Commits, sin `Co-Authored-By` ni líneas de atribución. Sin push ni tag.
- El recuadro de "cuentas de prueba" del login se queda por ahora.
- Los refresh tokens quedan fuera.

Las rutas son relativas a `app/frontend`.

---

### Task 1: Estado CANCELLED y cancelación (ítems 1-5 y 17)

**Files:** `src/types/index.ts`, `src/lib/order-status.ts`, `src/components/admin/{admin-dashboard,admin-order-detail,admin-orders-list}.tsx`, `src/components/store/{order-timeline,order-detail-view}.tsx`

- [ ] `OrderStatus` añade `"CANCELLED"`. `ORDER_STATUS_LABEL.CANCELLED = "Cancelado"`, `ORDER_STATUS_STYLE.CANCELLED = "bg-rojo-error/10 text-rojo-error border-rojo-error"`. No entra en `ORDER_STATUS_FLOW`.
- [ ] `availableNextStatuses("PENDING")` devuelve solo `["PAID"]`. Para `CANCELLED` sigue devolviendo `[]`.
- [ ] Dashboard: "Ingresos confirmados" excluye `PENDING` y `CANCELLED`.
- [ ] `OrderTimeline`: con `CANCELLED` devuelve un aviso "Pedido cancelado" en lugar de los pasos.
- [ ] Lista del panel: filtro "Cancelado" después de los del flujo, con su contador.
- [ ] Detalle del panel: botón "Cancelar pedido" (`variant="danger"`) en `PENDING` y `PAID`, con `window.confirm`. El bloque de acciones se muestra si hay estados siguientes o se puede cancelar. Hay dinero en juego si `status === "PAID"`, o `payment.status === "APPROVED"`, o `payment.status === "PENDING" && payment.mpPaymentId` (cobro en revisión). En ese caso la confirmación y un texto junto al botón dicen: "Cancelar no reembolsa: si ya hay dinero cobrado, hay que devolverlo a mano en Mercado Pago."
- [ ] Detalle del cliente: en un pedido `CANCELLED` con `payment.status === "APPROVED"`, la caja de pago no dice "Aprobado": muestra "Reembolso pendiente", el importe y "Este pedido se canceló. El reembolso se gestiona aparte."
- [ ] `npm run lint` y `npm run build`.
- [ ] Commit: `feat(orders): support cancelled orders`

### Task 2: Rol OWNER, referencia de dirección y límite de intentos (ítems 10, 11 y 14)

**Files:** `src/types/index.ts`, `src/app/admin/layout.tsx`, `src/store/auth.store.ts`, `src/components/admin/admin-users-view.tsx`, `src/components/store/{profile-view,address-form}.tsx`, `src/components/auth/{login-form,register-form}.tsx`, crear `src/hooks/use-cooldown.ts`

- [ ] Quitar `OWNER` de `Role`, de `RouteGuard allow`, de `isStaff` y de los mapas de etiquetas y estilos.
- [ ] `npm run lint`, `npm run build`. Commit: `refactor(auth): drop the removed OWNER role`
- [ ] `address-form.tsx`: al editar (`address` presente) `reference: values.reference ?? ""`; al crear sigue `values.reference || undefined`.
- [ ] Crear `src/hooks/use-cooldown.ts`:

```ts
"use client";

import { useCallback, useEffect, useState } from "react";
import { ApiRequestError } from "@/lib/api-client";

/** Bloquea un formulario unos segundos cuando el backend responde 429. */
export function useCooldown(ms = 15000) {
  const [cooling, setCooling] = useState(false);

  useEffect(() => {
    if (!cooling) return;
    const id = setTimeout(() => setCooling(false), ms);
    return () => clearTimeout(id);
  }, [cooling, ms]);

  const startOn429 = useCallback((err: unknown) => {
    if (err instanceof ApiRequestError && err.status === 429) setCooling(true);
  }, []);

  return [cooling, startOn429] as const;
}
```

- [ ] Login y registro: llamar `startOn429(err)` en cada `catch` (incluido el de Google), `disabled={cooling}` en el botón de envío y, en el login, `pointer-events-none opacity-60` en el botón de Google mientras `cooling`. El mensaje del 429 ya lo muestra el `toast` existente. Añadir `startOn429` a las dependencias del efecto de Google.
- [ ] `npm run lint`, `npm run build`. Commit: `fix(forms): allow clearing a reference and back off after a 429`

### Task 3: Límites del carrito y producto sin tamaños (ítems 6, 8 y 16)

**Files:** `src/store/cart.store.ts`, `src/components/store/{cart-view,product-detail}.tsx`

**Interfaces — Produces:** `MAX_LINES = 20`, `MAX_QUANTITY = 100`, `MAX_MODIFIERS = 20`, `lineMax(lines: CartLine[], line: Pick<CartLine, "lineId" | "productId" | "maxStock">): number`, `addItem(...)` devuelve el número de unidades agregadas.

El backend limita el stock por producto (suma todas sus líneas), y 100 unidades y 20 modificadores por línea, 20 líneas por pedido.

- [ ] En el store:

```ts
export const MAX_LINES = 20;
export const MAX_QUANTITY = 100;
export const MAX_MODIFIERS = 20;

/** Máximo para una línea: el stock es del producto, así que descuenta sus otras líneas. */
export function lineMax(
  lines: CartLine[],
  line: Pick<CartLine, "lineId" | "productId" | "maxStock">
) {
  const others = lines
    .filter((l) => l.productId === line.productId && l.lineId !== line.lineId)
    .reduce((sum, l) => sum + l.quantity, 0);
  return Math.max(0, Math.min(MAX_QUANTITY, line.maxStock - others));
}
```

- [ ] `addItem`: no crea una línea 21; agrega como mucho `lineMax - cantidad actual de la línea`; no agrega si eso es 0; actualiza `maxStock` de todas las líneas del producto con `product.stock`; devuelve lo agregado.
- [ ] `updateQuantity`: `Math.max(1, Math.min(quantity, lineMax(state.lines, l)))`.
- [ ] `cart-view`: el botón `+` se desactiva con `line.quantity >= lineMax(lines, line)`.
- [ ] `product-detail`: si `product.hasSizes && !product.sizes?.length`, botón desactivado con "No disponible". No se puede marcar un modificador 21 (`toast.error`). El selector de cantidad no pasa de `Math.min(product.stock, MAX_QUANTITY)`. Si `addItem` devuelve 0: `toast.error("No se pudo agregar: llegaste al stock disponible o al límite del pedido.")`; si devuelve menos de lo pedido: `toast.info` con las unidades agregadas; si no, el aviso de éxito actual.
- [ ] `npm run lint`, `npm run build`. Commit: `fix(cart): apply the order limits in the cart`

### Task 4: Checkout (ítems 7, 9, 13 y 16)

**Files:** `src/components/store/checkout-view.tsx`

El error de `ordersApi.create` llega como `ApiRequestError` con `message` y, en `VALIDATION_ERROR`, `details: {field, message}[]`.

- [ ] Si falla la creación del pedido: guardar `{ message, details: string[] }` (mensajes de `details` sin repetir) en el estado y mostrarlo en una caja `role="alert"` dentro del resumen, además del `toast`. Se limpia al reintentar y al quitar una línea.
- [ ] Cada línea del resumen tiene un botón "Quitar" (icono `Trash2`, `aria-label="Quitar del carrito"`) que llama `removeLine`.
- [ ] Tras crear el pedido: `clearCart()` de inmediato; después pedir la preferencia. Si hay URL, `window.location.assign(url)` (misma pestaña, sin `window.open`). Si la preferencia falla o no hay URL: `toast.error` diciendo que el pedido se creó pero el pago no se abrió, con el mensaje del error, y `router.push(/pedidos/{id})`.
- [ ] Mientras se redirige no debe verse "Tu carrito está vacío": no volver `submitting` a `false` en el camino de éxito y mostrar `LoadingState` cuando `submitting && lines.length === 0`.
- [ ] `npm run lint`, `npm run build`. Commit: `fix(checkout): keep one order per attempt and show why it failed`

### Task 5: Verificación del pago (ítems 12 y 15)

**Files:** `src/components/store/order-detail-view.tsx`, `src/services/payments.service.ts`, `src/hooks/use-async-data.ts`

Contexto: cada `refetch` pone la vista en "Cargando" (`data` pasa a `null`), lo que reinicia los efectos. Por eso el plazo se guarda en un `ref` y solo se recarga cuando algo cambió. Leer `app/backend/.../payments/dto/VerifyResponse.java` para los nombres de campos.

- [ ] `use-async-data`: `refetch` estable con `useCallback`.
- [ ] `verifyPayment` tipa también `orderStatus?: string` (es el estado del cobro en Mercado Pago, no el del pedido).
- [ ] Sondeo: solo con `order.status === "PENDING"` y `order.payment` presente; cada 15 s; se detiene a los 5 minutos contados desde el primer sondeo (`deadlineRef`). Recarga solo si `result.status !== payment.status`, o si hay un cobro en revisión nuevo (`status === "PENDING"`, `orderStatus` presente y aún no `inReview`).
- [ ] `inReview = payment?.status === "PENDING" && !!payment.mpPaymentId`. Con `inReview`: sin botón "Pagar ahora", y el texto "Tu pago está en revisión. Te avisaremos cuando se confirme." Si `createPreference` responde "Tu pago está en revisión": `toast.info` y `refetch`.
- [ ] "Ya pagué, verificar": `APPROVED` éxito; `PENDING` info (`message`, o "Tu pago está en revisión" si hay `orderStatus`, o el texto actual); `REJECTED` o `REFUNDED` error actual; `CANCELLED` info "El pedido está cancelado."; cualquier otro, info "El estado del pedido cambió.".
- [ ] `npm run lint`, `npm run build`. Commit: `fix(orders): poll less and show charges under review`

### Task 6: Imagen Docker del frontend

**Files:** `Dockerfile`, `.dockerignore`

- [ ] Etapa `runner`: `ENV HOSTNAME=0.0.0.0`, `COPY --chown=node:node` en las tres copias y `USER node` antes de `CMD`.
- [ ] `.dockerignore`: sustituir `.env` y `.env.local` por `.env*`.
- [ ] `docker build` de `app/frontend` y comprobar que el contenedor responde y no corre como root (`docker exec <id> whoami` devuelve `node`; `wget -qO- http://localhost:3001` dentro del contenedor responde).
- [ ] Commit: `chore(frontend): harden the Docker image`

### Task 7: Versión y documentación

**Files:** `app/frontend/package.json`, `app/frontend/package-lock.json`, `app/frontend/.env.example`, `CLAUDE.md`, `README.md`, `docs/cambios-frontend.md`, `docs/pendientes.md`

- [ ] `npm version 0.2.0 --no-git-tag-version` en `app/frontend`.
- [ ] `.env.example`: quitar "(Express)" del comentario.
- [ ] `CLAUDE.md`: el frontend ya se puede modificar (estructura, versión actual `0.2.0` y norma de "Pendientes/Frontend").
- [ ] `README.md`: el frontend se adaptó al backend nuevo (ya no "sin cambios"); `.env.local.example` pasa a `.env.example`; revisar cualquier otra mención.
- [ ] `docs/cambios-frontend.md`: marcar 1 a 17 como resueltos con su commit; actualizar la fecha y la cabecera. En "Al probar contra Spring" queda lo que no se haya probado.
- [ ] `docs/pendientes.md`: validar contra el código y mover a "Resueltos" el rol `OWNER` y la imagen Docker del frontend; actualizar el ítem de cancelar un pedido pagado; añadir: el login muestra cuentas de prueba con contraseñas públicas, incluida una `ADMIN` (quitar antes de producción).
- [ ] `npm run lint`, `npm run build`. Commit: `chore: release frontend 0.2.0`

### Verificación final (la hace el controlador)

- Registrar `cliente@test.com` / `test123` y `admin@coffeevibes.com` / `admin123` en la base de desarrollo (el segundo, con rol `ADMIN`).
- `docker compose up -d --build` desde `app/`; borrar `cv_token` y `cv_cart`.
- Navegador: login, límites del carrito, checkout, cancelar desde el panel, pedido cancelado en la vista del cliente, 429.
- Google y sandbox de Mercado Pago, con el usuario.
