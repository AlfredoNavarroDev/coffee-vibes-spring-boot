# Coffee Vibes

E-commerce de cafetería con catálogo, carrito, pedidos y pagos vía Mercado Pago.

## Stack

| Capa | Tecnología |
|------|-----------|
| Frontend | Next.js 16 · React 19 · Tailwind v4 · Zustand · React Hook Form |
| Backend | Express.js 5 · Node.js · Prisma 7 · PostgreSQL |
| Auth | JWT + Google OAuth (`@react-oauth/google`) |
| Pagos | Mercado Pago SDK v2 |
| Deploy | Docker Compose (backend + frontend) |

## Estructura

```
coffee_vibes/
├── app/
│   ├── docker-compose.yml
│   ├── backend/
│   │   ├── src/
│   │   │   ├── modules/
│   │   │   │   ├── auth/          # Login, registro, Google OAuth
│   │   │   │   ├── users/         # Perfil de usuario
│   │   │   │   ├── addresses/     # Direcciones de entrega
│   │   │   │   ├── catalog/       # Productos y categorías
│   │   │   │   ├── orders/        # Pedidos
│   │   │   │   └── payments/      # Integración Mercado Pago
│   │   │   ├── shared/
│   │   │   │   ├── middlewares/   # Auth, roles, error handler
│   │   │   │   └── validators/
│   │   │   └── config/            # DB, env, Swagger
│   │   └── prisma/
│   │       ├── schema.prisma      # Modelos DB
│   │       └── migrations/
│   └── frontend/
│       └── src/
│           ├── app/
│           │   ├── (store)/       # Tienda pública (home, catálogo, carrito, checkout, pedidos)
│           │   ├── (auth)/        # Login, registro
│           │   ├── admin/         # Panel de administración
│           │   └── orders/[id]/   # Resultado de pago (success/failure/pending)
│           ├── components/
│           │   ├── store/         # Vistas de la tienda
│           │   ├── admin/         # Vistas del admin
│           │   ├── auth/          # Formularios + route guard
│           │   └── ui/            # Componentes base
│           ├── services/          # Llamadas a la API (axios)
│           ├── store/             # Estado global (Zustand): auth, carrito
│           └── hooks/
```

## Modelos de base de datos

`User` → `Address` → `Order` → `OrderItem` → `Product` / `ProductSize` / `ProductModifier`
`Order` → `Payment` (Mercado Pago)

Roles: `CUSTOMER` | `ADMIN`
Estados de pedido: `PENDING → PAID → PREPARING → READY → DELIVERED`
Tamaños: `SMALL | MEDIUM | LARGE`

## Levantar en desarrollo

**Prerrequisito:** Docker corriendo (para PostgreSQL).

```bash
# 1. Base de datos
cd app
docker compose up -d postgres

# 2. Backend (http://localhost:3000)
cd backend
npm install
npx prisma migrate dev
npm run db:seed
npm run dev

# 3. Frontend (http://localhost:3001)
cd ../frontend
npm install
npm run dev
```

## Levantar con Docker Compose (completo)

```bash
cd app
docker compose up --build
```

Backend en `http://localhost:3000` · Frontend en `http://localhost:3001` · Swagger en `http://localhost:3000/api/docs`

## Variables de entorno

**Backend** (`app/backend/.env`): ver `.env.example`
**Frontend** (`app/frontend/.env.local`): ver `.env.local.example`

Claves necesarias: `DATABASE_URL`, `JWT_SECRET`, `GOOGLE_CLIENT_ID`, `MP_ACCESS_TOKEN`, `NEXT_PUBLIC_API_URL`, `NEXT_PUBLIC_GOOGLE_CLIENT_ID`
