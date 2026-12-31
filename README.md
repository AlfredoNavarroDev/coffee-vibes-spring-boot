# Coffee Vibes

E-commerce de una cafetería: catálogo, carrito, pedidos con reserva de stock, pagos con Mercado Pago y panel de administración.

![Java](https://img.shields.io/badge/Java-21-orange) ![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4-6DB33F) ![Next.js](https://img.shields.io/badge/Next.js-16-black) ![PostgreSQL](https://img.shields.io/badge/PostgreSQL-15%2B-4169E1)
[![CI](https://github.com/AlfredoNavarroDev/coffee-vibes-spring-boot/actions/workflows/ci.yml/badge.svg)](https://github.com/AlfredoNavarroDev/coffee-vibes-spring-boot/actions/workflows/ci.yml)

El backend se migró de **Express + Prisma** a **Spring Boot** conservando el contrato de API que consume el frontend Next.js, con un esquema de base de datos propio.

## Demo

- **Tienda:** <https://coffee-vibes-spring-boot.vercel.app>
- **Swagger UI:** <https://coffee-vibes-api.onrender.com/api/api-docs>

> El backend usa el plan gratuito de Render y se duerme tras un rato sin uso. La primera visita puede tardar **unos 3 minutos** en responder; la tienda muestra un aviso mientras espera.

**Recorrido:** regístrate con un email cualquiera, añade productos al carrito, crea una dirección y haz el pedido.

**Pago (modo prueba, no se cobra dinero):** Mercado Pago pide iniciar sesión con un **comprador de prueba**, que solo puede crear el titular de una cuenta de Mercado Pago en su panel de desarrolladores (Cuentas de prueba, país Perú). Este repositorio no publica credenciales. Ya en el checkout, usa una [tarjeta de prueba](https://www.mercadopago.com.pe/developers/es/docs/your-integrations/test/cards), con titular `APRO` y documento "Otro" `123456789`:

| Tarjeta | Número | CVV | Vence |
|---------|--------|-----|-------|
| Mastercard | `5031 7557 3453 0604` | `123` | `11/30` |
| Visa | `4009 1753 3280 6176` | `123` | `11/30` |

El panel de administrador no es público.

## Funcionalidades

**Cliente**
- Catálogo con tamaños y extras, y carrito persistente en el navegador.
- Registro e inicio de sesión con email o con Google.
- Direcciones de entrega, con una por defecto.
- Pedidos a domicilio o para recoger, pago con Mercado Pago y seguimiento del estado.

**Administrador**
- Gestión de pedidos: avance de estados y cancelación.
- Listado de usuarios.
- API para gestionar productos, categorías y stock.

## Aspectos técnicos destacados

- **Concurrencia:** el stock se comprueba y descuenta en una sola sentencia; los cambios de un pedido bloquean su fila, lo que ordena el webhook, la verificación, la tarea de vencimiento y el administrador.
- **Pagos idempotentes:** cada cobro se aplica una sola vez aunque el aviso se repita. El webhook verifica la firma HMAC y lee el cobro desde Mercado Pago, sin confiar en el cuerpo recibido.
- **Precios calculados en el servidor** y copias de dirección y producto en cada pedido, para que el historial no cambie.
- **Seguridad:** Spring Security con JWT, roles `CUSTOMER` y `ADMIN`, límite de peticiones en el inicio de sesión, CORS por coincidencia exacta y contenedores sin privilegios.
- **Esquema versionado** con Flyway y validado por Hibernate al arrancar.
- **Tests en tres capas:** unitarios, de integración con Testcontainers y de extremo a extremo con MockMvc.

## Stack

| Capa | Tecnología |
|------|-----------|
| Frontend | Next.js 16 · React 19 · Tailwind v4 · Zustand · React Hook Form |
| Backend | Java 21 · Spring Boot 4 · Spring Data JPA/Hibernate · Maven |
| Base de datos | PostgreSQL 15+ (Neon), esquema gestionado con Flyway |
| Autenticación | Spring Security · JWT (jjwt) · Google |
| Pagos | Mercado Pago Checkout Pro (`sdk-java`) |
| Documentación de API | springdoc-openapi (Swagger UI) |
| Tests | JUnit 5 · Mockito · MockMvc · Testcontainers |
| Contenedores | Docker Compose |

## Arquitectura

```mermaid
flowchart LR
    U[Navegador] --> F[Next.js :3001]
    F -->|REST + JWT| B[Spring Boot :3000 /api]
    B --> D[(PostgreSQL)]
    B -->|preferencias y consultas| M[Mercado Pago]
    M -->|webhook firmado| B
    B -->|verifica id_token| G[Google]
```

El backend se organiza por funcionalidad, y cada módulo tiene sus capas de controller, service y repository:

```
app/
├── backend/src/main/java/com/alfredontdev/coffeevibes/
│   ├── auth/        # Registro, login, Google
│   ├── users/       # Usuarios
│   ├── catalog/     # Productos y categorías
│   ├── addresses/   # Direcciones de entrega
│   ├── orders/      # Pedidos y sus estados
│   ├── payments/    # Cobros, webhook y vencimiento
│   └── shared/      # Seguridad, errores, configuración, health
├── frontend/                  # Next.js
├── legacy-backend-express/    # Backend original: solo referencia de contrato
└── docker-compose.yml
```

## Inicio rápido

Requiere JDK 21, Node.js 22.18 o superior y Docker.

```bash
# 1. Base de datos
docker run -d --name coffeevibes-db -p 5432:5432 \
  -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=coffeevibes postgres:16

# 2. Backend (http://localhost:3000)
cd app/backend
CORS_ORIGIN=http://localhost:3001 ./mvnw spring-boot:run

# 3. Frontend (http://localhost:3001), en otra terminal
cd app/frontend
cp .env.example .env.local && npm install && npm run dev
```

El catálogo de ejemplo se carga solo. Docker Compose, el administrador, Neon, Google, Mercado Pago, el webhook y las variables de entorno están en **[docs/desarrollo-local.md](docs/desarrollo-local.md)**.

## Documentación

| Documento | Contenido |
|-----------|-----------|
| [Desarrollo local](docs/desarrollo-local.md) | Cómo levantar el proyecto y conectar los servicios |
| [Despliegue](docs/despliegue.md) | Neon, Render y Vercel, y el CI de GitHub Actions |
| [API y reglas de negocio](docs/api.md) | Rutas, permisos, errores, pedidos y pagos |
| [Pendientes](docs/pendientes.md) | Deuda técnica y decisiones diferidas |
| [Auditoría de base de datos](docs/auditoria-base-de-datos.md) | Revisión del esquema |
| [Especificaciones y planes](docs/superpowers/) | Diseño de cada etapa de la migración |
| Swagger UI | `http://localhost:3000/api/api-docs` con el backend levantado |

## Estado

Migración completada. Backend `3.0.2`, frontend `1.1.1`, con CI en GitHub Actions y [demo desplegada](#demo) en Render, Vercel y Neon ([guía](docs/despliegue.md)). Lo que queda por hacer está en los [pendientes](docs/pendientes.md).

Siguiente versión prevista, `3.1.0`: refresh tokens y cierre de sesión en el servidor.

## Historia del proyecto

Esta es la tercera generación de Coffee Vibes. La versión mayor identifica la generación.

| Versión | Repositorio | Tecnología |
|---------|-------------|------------|
| 1.x | [irds](https://github.com/AlfredoTec/irds) | Proyecto original, con vistas EJS |
| 2.x | [coffee_vibes](https://github.com/AlfredoNavarroDev/coffee_vibes) | Express + Prisma y frontend Next.js |
| 3.x | Este repositorio | Spring Boot con el frontend Next.js adaptado |

## Autoría

El backend en Spring Boot (3.x) lo desarrolló Alfredo Navarro. El frontend nació en la versión 2.x, un proyecto en equipo de Tecsup, donde lo hizo en su mayor parte [eliascardenas-hub](https://github.com/eliascardenas-hub), con aportes de otros compañeros. En esta versión, Alfredo lo adaptó al nuevo backend.
