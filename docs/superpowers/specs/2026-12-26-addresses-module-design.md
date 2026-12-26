# Diseño: módulo `addresses` (etapa 4)

Fecha: 2026-12-26. Versión del backend: `3.0.0-alpha.3`.

## Objetivo

Migrar las direcciones de Express a Spring Boot con el mismo contrato de API. Referencia: `app/legacy-backend-express/src/modules/addresses/`.

No hay migración nueva: la tabla `Address`, sus restricciones y la clave foránea compuesta de `Order` ya están en `V1__schema.sql`.

## API

Todos los endpoints exigen JWT y actúan solo sobre las direcciones del usuario autenticado. Un `ADMIN` no tiene excepción.

| Método y ruta | Respuesta | Mensaje |
|---|---|---|
| `GET /api/addresses` | 200, lista ordenada por `id` descendente | |
| `GET /api/addresses/{id}` | 200 | |
| `POST /api/addresses` | 201 | `Direccion creada` |
| `PUT /api/addresses/{id}` | 200, actualización parcial | `Direccion actualizada` |
| `DELETE /api/addresses/{id}` | 200, sin `data` | `Direccion eliminada` |

Cada dirección se devuelve con `id`, `userId`, `street`, `city`, `reference` (presente aunque sea `null`) e `isDefault`. `createdAt` no se expone.

### Validación

- Crear: `street` y `city` obligatorios y no formados solo por espacios (`Calle requerida`, `Ciudad requerida`). `reference` e `isDefault` opcionales; una `reference` vacía se guarda como `null` e `isDefault` ausente es `false`.
- Editar: un campo ausente o `null` no cambia. `street` y `city`, si vienen, no pueden quedar vacíos ni en blanco (`Calle no puede estar vacia`, `Ciudad no puede estar vacia`). Una `reference` vacía se guarda como cadena vacía, igual que en Express.
- Los campos desconocidos, como `userId` o `id`, se ignoran.

### Errores

| Caso | Estado y código | Mensaje |
|---|---|---|
| No existe | 404 `NOT_FOUND` | `Direccion no encontrada` |
| Es de otro usuario, al ver | 403 `FORBIDDEN` | `No tienes permiso para acceder a esta direccion` |
| Es de otro usuario, al editar | 403 `FORBIDDEN` | `No tienes permiso para modificar esta direccion` |
| Es de otro usuario, al borrar | 403 `FORBIDDEN` | `No tienes permiso para eliminar esta direccion` |
| `id` no numérico | 400 `VALIDATION_ERROR`, detalle en el campo `id` | `ID invalido` |

`ForbiddenException` es nueva, en `shared/error`, porque tiene tres usos. El mensaje `ID invalido` se resuelve con un `@ExceptionHandler` local del controller; el manejador global conserva `Valor inválido` para los demás módulos.

## Componentes

Paquete `addresses/`, con la misma estructura que `users/` y `catalog/`:

- `entity/Address`: `userId` es un `Integer`, sin relación JPA. `createdAt` no se mapea; la base le pone su valor por defecto.
- `repository/AddressRepository`: listado por usuario y un `@Modifying` que desmarca la default del usuario, excluyendo opcionalmente un `id`.
- `service/AddressService`: propiedad, validez de la default y transacciones.
- `controller/AddressController`.
- `dto/`: peticiones de creación y edición, y respuesta.

En `users/`, `UserRepository` gana una consulta que bloquea la fila del usuario (`PESSIMISTIC_WRITE`).

## Una sola dirección default

El índice único parcial no es diferible, así que la default anterior se desmarca antes de insertar o actualizar la nueva, en la misma transacción.

Toda escritura (crear, editar y borrar) sigue este orden:

1. Bloquear la fila del usuario.
2. Cargar la dirección y comprobar que existe y es suya (editar y borrar).
3. Si `isDefault` es `true`, desmarcar las demás.
4. Guardar o borrar.

El bloqueo es incondicional porque Hibernate actualiza todas las columnas: una edición de la calle hecha con una lectura antigua podría restaurar `isDefault` y chocar con el índice, o deshacer el cambio de otra petición. Por la misma razón se bloquea antes de cargar. Excluir el `id` editado en el paso 3 evita que la entidad cargada quede desfasada respecto a la base.

Con dos peticiones simultáneas, ambas terminan bien y queda como default la última.

Borrar la default no promueve otra. Borrar una dirección usada en pedidos es válido: la base pone `addressId` en `NULL` y el pedido conserva su copia.

## Diferencias con Express

| Caso | Express | Spring |
|---|---|---|
| Calle o ciudad solo con espacios | Se aceptaba | 400 |
| `userId` o `id` en el cuerpo de `PUT` | Se escribían en la base | Se ignoran |
| `"reference": null` en `PUT` | 400 | Sin cambio |
| `"reference": null` en `POST` | 400 | Se acepta |
| `"isDefault": null` en `POST` | 400 | Se acepta |
| `"isDefault": null` en `PUT` | 400 | Se acepta |

El frontend no envía ninguno de estos valores en su uso normal.

## Tests

- Unitarios (`AddressService`): propiedad, 404 y 403, valores por defecto, actualización parcial y orden del bloqueo y el desmarcado.
- Integración (`@DataJpaTest`): orden del listado y desmarcado, con y sin `id` excluido.
- E2E: los cinco endpoints, 401, validaciones, errores de la tabla, sustitución de la default, conteo de direcciones en `GET /users` y borrado de una dirección usada en un pedido.
- Concurrencia: dos hilos marcando default a la vez no producen errores y dejan exactamente una.

Los tests borran las direcciones que crean, para que los que eliminan usuarios no fallen por la clave foránea.

## Cierre de la etapa

Actualizar `README.md`, `docs/pendientes.md`, el estado de la etapa en `CLAUDE.md` y la versión en `pom.xml` y `OpenApiConfig.java`.

## Fuera de alcance

Paginación del listado, promoción automática de otra default, módulos `orders` y `payments`, y cambios en el frontend.
