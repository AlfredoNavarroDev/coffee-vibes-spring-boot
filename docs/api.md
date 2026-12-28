# API y reglas de negocio

Todas las rutas van bajo `/api`. Con el backend levantado, Swagger UI está en `http://localhost:3000/api/api-docs` y el JSON de OpenAPI en `http://localhost:3000/api/v3/api-docs`. Son públicos también con el perfil `prod`.

## Rutas

| Método y ruta | Acceso |
|---------------|--------|
| `GET /health` | Público |
| `POST /auth/register`, `/auth/login`, `/auth/google` | Público |
| `GET /auth/me` | Autenticado |
| `GET /addresses`, `/addresses/{id}`, `POST /addresses`, `PUT` y `DELETE /addresses/{id}` | Autenticado, solo las propias |
| `GET /products`, `/products/{id}`, `/categories` | Público |
| `POST /products`, `PUT /products/{id}`, `PATCH /products/{id}/stock`, `DELETE /products/{id}` | `ADMIN` |
| `POST /categories`, `PUT /categories/{id}` | `ADMIN` |
| `GET /users` | `ADMIN` |
| `GET /orders`, `/orders/{id}` | Autenticado: el cliente ve los suyos, `ADMIN` todos |
| `POST /orders` | Autenticado |
| `PATCH /orders/{id}/status` | `ADMIN` |
| `POST /payments/create-preference` | Autenticado, dueño del pedido |
| `GET /payments/{orderId}` | Autenticado, dueño del pedido |
| `POST /payments/verify/{orderId}` | Autenticado, dueño del pedido |
| `POST /payments/webhook` | Público, con firma de Mercado Pago |

## Autenticación y errores

La autenticación usa el header `Authorization: Bearer <token>`. Los errores tienen este formato:

```json
{ "success": false, "error": { "code": "VALIDATION_ERROR", "message": "Datos inválidos", "details": [] } }
```

`/auth/login`, `/auth/google` y `/auth/register` tienen un límite de peticiones por minuto y dirección, con un contador por ruta: 10, 10 y 5. Al superarlo responden 429 `TOO_MANY_REQUESTS` "Demasiados intentos, espera un momento". El contador está en memoria y usa la dirección de la conexión: detrás de un proxy (y puede que también detrás de Docker) varios usuarios comparten el mismo. Detrás de un proxy de confianza hay que definir `SERVER_FORWARD_HEADERS_STRATEGY=native`; sin proxy no se debe activar.

## Pedidos

Crear un pedido reserva el stock, y solo cancelarlo lo devuelve. Los precios se calculan en el servidor y el envío a domicilio cuesta 5.00.

| Estado actual | Puede pasar a |
|---------------|---------------|
| `PENDING` | `PAID`, `CANCELLED` |
| `PAID` | `PREPARING`, `READY`, `DELIVERED`, `CANCELLED` |
| `PREPARING` | `READY`, `DELIVERED` |
| `READY` | `DELIVERED` |
| `DELIVERED`, `CANCELLED` | ninguno |

Límites de un pedido: 20 líneas, 100 unidades por línea y 20 modificadores por línea (400 `VALIDATION_ERROR`). Un decimal en un campo entero del cuerpo (`"quantity": 1.5`) responde 400 `BAD_REQUEST`.

Cancelar un pedido pagado lo hace un `ADMIN`: devuelve el stock, pero **no reembolsa nada**. El reembolso se hace a mano en Mercado Pago; si consta un cobro aprobado, el log lo recuerda con `Refund needed`.

## Pagos

- Mientras conste un cobro en revisión, `create-preference` responde 400 "Tu pago está en revisión". No elimina los cobros dobles: un checkout abierto antes sigue pudiendo pagarse, y el backend solo conoce el cobro en revisión si le llegó por el webhook o la verificación.
- Cada cobro de Mercado Pago se procesa una sola vez, llegue por el webhook, por la verificación o por la tarea de vencimiento.
- Un rechazo no cambia el pedido y el stock sigue reservado.
- Un reembolso o contracargo marca el cobro como `REFUNDED`, pero no cambia el estado del pedido.
- Los pedidos sin pagar se cancelan y devuelven su stock cuando pasan `ORDER_PAYMENT_TTL` más 15 minutos (la tarea corre cada 5 minutos), salvo que conste un cobro aprobado o en revisión, o que Mercado Pago no responda.
- Un cobro para un pedido cancelado o ya pagado se guarda y se registra en el log para reembolsarlo a mano, siempre que llegue el aviso del webhook (la verificación y el vencimiento solo consultan pedidos en `PENDING`).
- Los cobros creados más de 5 minutos antes que el pedido se ignoran: son de otro pedido que tuvo el mismo id.
