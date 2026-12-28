# Coffee Vibes — Frontend

Tienda en línea para Coffee Vibes, construida con **Next.js 16 (App Router)**,
**TypeScript**, **Tailwind CSS v4** y **Zustand**. Consume la API REST del
backend (Spring Boot).

## Stack

- **Next.js 16** (App Router, Server + Client Components)
- **TypeScript**
- **Tailwind CSS v4** con paleta de marca personalizada
- **Zustand** — estado de autenticación y carrito (persistidos en `localStorage`)
- **axios** — cliente HTTP con interceptores de JWT
- **react-hook-form + zod** — formularios y validación
- **sonner** — notificaciones (toasts)
- **lucide-react** — iconografía

## Estructura de carpetas

```
src/
├─ app/
│  ├─ (auth)/login, /registro          → páginas de autenticación
│  ├─ (store)/                          → tienda pública (header + footer)
│  │  ├─ page.tsx                       → home
│  │  ├─ tienda/                        → catálogo y detalle de producto
│  │  ├─ carrito/, checkout/            → flujo de compra
│  │  ├─ pedidos/                       → historial y detalle (cliente)
│  │  └─ perfil/                        → datos de cuenta y direcciones
│  ├─ admin/                            → panel ADMIN (sidebar propio)
│  │  ├─ pedidos/, productos/, categorias/
│  └─ orders/[id]/success|failure|pending → resultado del pago
├─ components/                          → ui/, layout/, store/, admin/, auth/
├─ services/                            → funciones que llaman a cada módulo de la API
├─ store/                               → auth.store.ts, cart.store.ts (Zustand)
├─ hooks/use-async-data.ts              → fetch con loading/error genérico
├─ lib/                                 → api-client, utils, order-status
└─ types/index.ts                       → tipos del contrato de la API
```

## Cómo correrlo

### 1. Backend primero

El backend **debe** estar corriendo en `http://localhost:3000` (o donde lo
configures) antes de usar el frontend. Cómo levantarlo, con sus variables de
entorno, está en el [README del repositorio](../../README.md).

> ⚠️ **Puertos**: este frontend corre en el **puerto 3001** para no chocar con
> el backend (puerto 3000). Ya está configurado en `package.json`
> (`next dev -p 3001`). El backend necesita `CORS_ORIGIN` y `FRONTEND_URL`
> con `http://localhost:3001`.

### 2. Frontend

```bash
cd app/frontend
npm install
cp .env.example .env.local   # ajusta NEXT_PUBLIC_API_URL si es necesario
npm run dev
```

Abre `http://localhost:3001`.

## Cuentas de prueba

La pantalla de login las muestra. El backend no las crea: hay que registrarlas
en la base de desarrollo, y la segunda necesita el rol `ADMIN` (por ejemplo,
con `ADMIN_EMAIL` y `ADMIN_PASSWORD` en el primer arranque).

| Rol      | Email                     | Password  |
|----------|---------------------------|-----------|
| Cliente  | cliente@test.com          | test123   |
| Admin    | admin@coffeevibes.com     | admin123  |

Inicia sesión como `admin` para ver el enlace **Panel** en el header y acceder
a `/admin`. No uses estas cuentas en producción.

## Flujo de pago (Mercado Pago)

1. El cliente arma su carrito y va a `/checkout`.
2. Se crea el pedido (`POST /api/orders`) y se vacía el carrito.
3. Se crea la preferencia de pago (`POST /api/payments/create-preference`).
4. Se redirige la misma pestaña al `initPoint` de Mercado Pago. Si falla, se
   abre el detalle del pedido para reintentar sin crear otro.
5. Mercado Pago vuelve a `/pedidos/{id}`.
6. El estado del pedido se actualiza con el webhook que llega al **backend**
   (`POST /api/payments/webhook`) o con la verificación desde el detalle.

El pago necesita `MP_ACCESS_TOKEN` en el backend, y el webhook,
`MP_WEBHOOK_SECRET` y una URL pública.

## Diseño

La identidad visual se inspira en las fichas de catación de café de
especialidad: paleta basada en tonos reales de tueste (no terracota genérica),
tipografía `Fraunces` (display) + `Inter` (texto) + `JetBrains Mono` (precios,
códigos de pedido, datos), y un sello circular de origen como elemento gráfico
distintivo de la marca.
