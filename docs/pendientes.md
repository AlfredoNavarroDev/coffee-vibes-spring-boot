# Pendientes y deuda técnica

Registro vivo de lo que se difirió a propósito durante la migración. Se revisa al cerrar cada módulo (ver la norma en `CLAUDE.md`, sección "Pendientes"): cada ítem se valida contra el código actual, se marca como resuelto, sigue abierto o se descarta, y se agregan los nuevos que hayan surgido.

**Última revisión:** 2026-12-26, tras cerrar `addresses`.

## Cómo mantener este archivo

- Un ítem resuelto se mueve a "Resueltos" con la fecha y el commit o PR que lo cerró; no se borra.
- Un ítem descartado se mueve a "Descartados" con el motivo.
- Todo ítem nuevo lleva: qué es, por qué se difirió y en qué etapa debería tratarse.
- Antes de marcar algo como resuelto, comprobarlo en el código o con un test, no de memoria.

## Abiertos

### Para la etapa `orders`
Diferido porque el módulo `orders` todavía no existe en Spring.

- **Crítico:** comprobar que `addressId` es del usuario y responder con el error de contrato (la base lo impide, pero saldría como 409 genérico).
- **Alta:** comprobar y descontar stock dentro de la transacción con `UPDATE ... SET stock = stock - n WHERE stock >= n`, sumando las líneas del mismo producto. `PATCH /products/{id}/stock` fija un valor absoluto (última escritura gana, es lo esperado) y el lock pesimista solo protege las escrituras del admin.
- **Alta:** definir cuándo se reserva y cuándo se libera el stock; no permitir pagar un pedido sin stock reservado.
- **Media:** definir las transiciones de estado válidas (hoy un admin puede pasar de `PENDING` a `DELIVERED`).
- **Media:** exigir tamaño en productos con `hasSizes`; rechazar modificadores inactivos o de otro producto y tamaños de otro producto.
- **Media:** cancelación y vencimiento de pedidos `PENDING`. `CANCELLED` existe en la base, pero la API no lo asigna ni lo acepta hasta que el frontend lo conozca.
- Copiar dirección, nombre de producto, tamaño y nombre de modificador al crear el pedido, y construir `address`, `product.name`, `productSize` y `modifier.name` de la respuesta desde esas copias, también si la dirección se borró (`addressId` en `null`).
- Paginar el listado de pedidos si el contrato lo permite.
- Leer la dirección, al crear el pedido, bajo `UserRepository.lockById` (o con un lock sobre la fila). Sin él se puede copiar texto desactualizado mientras hay una edición en curso, o responder un 409 genérico si la dirección se borra a la vez.

### Para la etapa `payments`
Diferido porque el módulo `payments` todavía no existe en Spring.

- **Crítico:** procesar cada pago una sola vez, dentro de una transacción; un rechazo repetido (verify o webhook) no puede reponer stock dos veces.
- **Alta:** pasar a `PAID` solo desde `PENDING`.
- Registrar una fila por intento (`Payment` 1:N) y devolver un solo `payment`: el aprobado o, si no hay, el más reciente.
- Un segundo cobro aprobado del mismo pedido se puede guardar; decidir cómo avisar y reembolsar.

### Para el cut-over a producción
- **`sslmode=require` contra Neon.** Nunca se ejercitó la conexión real; los tests usan Testcontainers sin SSL.
- **Generar siempre un `JWT_SECRET` nuevo** (32 bytes como mínimo), sea cual sea la longitud del de Express. La base empieza vacía y los ids se reasignan: un token antiguo de Express firmado con el mismo secreto podría corresponder a una cuenta nueva, con el id y el rol que lleva el token. Se difirió porque el secreto se define al desplegar. Las sesiones existentes dejan de valer.
- **Orígenes CORS por prefijo.** El match por prefijo (copiado de Express) acepta orígenes parecidos, por ejemplo `https://app.example.com.evil.io`. Decidir si se endurece a coincidencia exacta o se mantiene por paridad.
- **Imagen Docker corre como root.** Añadir usuario sin privilegios en el `Dockerfile`. Se difirió porque el despliegue a producción está fuera del alcance actual.
- **`.env` no lo lee `spring-boot:run`.** Documentar cómo cargar variables en desarrollo o añadir un mecanismo. Se difirió porque el perfil `dev` trae los valores necesarios para desarrollar y Docker Compose sí lee el archivo.
- **El JWT de quien pre-registró un email sigue valiendo después de que Google vincule la cuenta**, hasta que expira (24 h por defecto). Revocarlo exige una columna nueva; con el esquema en Flyway ya es posible añadirla en una migración. Decidir antes del cut-over.
- **Locking optimista (`@Version`) en productos.** Se descartó cuando el esquema era de Prisma. Ahora una migración Flyway puede añadir la columna, pero el cliente tendría que enviar la versión y eso cambia el contrato. Hoy se usa lock pesimista. Decidir si merece la pena antes de producción.
- **Una coincidencia por email sobrescribe un `googleId` distinto que la cuenta ya tuviera** (igual que Express). Rechazarlo es una decisión de producto, por eso no se cambió. Decidir antes de producción.
- **`/auth/*` no tiene verificación de email, recuperación de contraseña, refresh tokens ni rate limiting.** Queda fuera del alcance de la migración. Decidir antes de producción.
- **El frontend todavía menciona el rol `OWNER`** (guardas de rutas, etiquetas y el tipo `Role`), que el backend no emite. El frontend no se modifica en esta migración. Tratar al probarlo contra Spring.
- **`GoogleApiTokenVerifier` nunca ha verificado un token real de Google.** Los tests no pueden emitir uno. Probarlo con el frontend antes de `2.0.0`.

### Calidad y robustez
- **El listado de usuarios (`GET /users`) no tiene paginación** (sección 4 de la auditoría). Se difirió porque paginar cambia el contrato que consume el frontend y con el volumen actual no se nota. Tratar antes de producción.
- **El handler genérico de `ErrorResponse` no loguea los 5xx.** Casos como `MissingPathVariableException` darían 500 con código `INTERNAL_SERVER_ERROR` y mensaje en inglés, sin traza. Loguear en `error` y mapear 500 a `INTERNAL_ERROR` con el mensaje en español. Se difirió porque ningún endpoint actual provoca esos casos.
- **Faltan tests** del 503 (`AsyncRequestTimeoutException`), del header `Allow` en un 405 y de una carrera en `update` de categorías. Se difirió porque son caminos secundarios: el 503 y el `Allow` los pone Spring, y el `update` se apoya en la misma restricción única que sí se prueba en la creación. Añadirlos antes de producción.
- **Los tests de concurrencia de `catalog` usan `deleteAll()`** sobre tablas compartidas y tardan unos 30 s cada uno. Los de `addresses` ya limpian solo lo que crean; los de `catalog` deben cambiarse en `orders`, cuando haya filas con FK a productos. Se difirió porque todavía no existen esas filas desde Spring.
- **Imports sin ordenar** en `GlobalExceptionHandler` y nombres totalmente cualificados en algunos tests. Se difirió porque es solo estilo. Ordenarlos al volver a tocar esos archivos.
- **Registro informa cualquier `DataIntegrityViolationException` como "El email ya está registrado" y no la loguea**, así que otra violación de restricción quedaría oculta. Se asumió que solo puede ser la carrera por el email. Tratar al endurecer el manejo de errores, antes de producción.
- **Ningún test e2e prueba que el registro ignora `role` e `id` en el cuerpo.** Hoy `RegisterRequest` no tiene esos campos; falta el test que proteja contra una regresión. Añadirlo en la próxima etapa que toque `auth` o antes de producción.
- **Los nombres, y la calle y la ciudad de las direcciones, formados solo por espacios Unicode (por ejemplo `U+3000`) pasan la validación Java** y pueden chocar con el `CHECK` de la base, que respondería un 409 genérico en lugar de 400. Es un caso límite. Tratar al endurecer la validación, antes de producción.
- **Falta un test del login con Google que vincule una cuenta cuyo email difiere solo en mayúsculas.** La búsqueda por email está probada, pero no este camino. Se difirió porque el cambio del esquema no tocó la lógica de vinculación. Añadirlo en la próxima etapa que toque `auth`.
- **Los casos antiguos de `SchemaTest` (`rejectsInvalidRows` y los tests sueltos) no comprueban qué restricción falló**, así que una fila podría rechazarse por otra regla. Los casos nuevos sí lo hacen. Se difirió porque los tests pasan y es una mejora de precisión, no un fallo conocido. Unificarlos cuando se vuelva a tocar el esquema.
- **El catálogo de ejemplo (`db/seed`) también se carga en producción.** Se mantuvo así para que una base vacía quede utilizable. Decidir antes del primer arranque contra la base definitiva; una vez aplicada V2 en una base, quitar `db/seed` de las ubicaciones requiere tratar su historial de Flyway.
- **`ProductService.update` comprueba `productType` después de aplicar otros cambios**, lo que puede provocar un `UPDATE` intermedio por auto-flush (la transacción se revierte igual). Se difirió porque no afecta al resultado. Mover la comprobación antes de los setters al volver a tocar el servicio.
- **El mensaje de una `IOException` al verificar un token de Google se loguea sin sanear.** Un token con JSON malformado podría meter nombres de claves elegidos por el cliente en un `warn` (no valores ni el token). Se difirió porque solo llega al log y se detectó en una revisión final, con la etapa ya cerrada; tratar antes de producción.
- **La carrera de edición de direcciones espera a que haya cualquier bloqueo pendiente** (`pg_locks`) y, si falla, no espera al hilo de la petición antes de limpiar. Podría dar resultados confusos si otro test compartiera la base a la vez; hoy no ocurre. Tratar antes de producción.

### Diferencias de contrato aceptadas (revisar si el frontend las nota)
- **Ruta desconocida sin token** responde 401; Express respondía 404.
- **Origen CORS rechazado** responde 403 plano.
- **`PUT` sin cambios** no actualiza `updatedAt` (Prisma sí lo haría).
- **`/categories`** no tiene handlers de `DELETE` ni `PATCH`.
- **Cambios de contrato del esquema propio:** emails sin distinguir mayúsculas, 400 para `productType` desconocido, `basePrice` negativo y nombres de categoría sin letras ni números, y los modificadores inactivos ya no aparecen en las respuestas de productos. La tabla está en `superpowers/specs/2026-12-26-db-schema-flyway-design.md`, sección "Contrato de la API".
- **Direcciones:** calle o ciudad solo con espacios responde 400, `userId` e `id` en el cuerpo se ignoran y `"reference": null` en `PUT` no cambia nada (Express respondía 400). Express también respondía 400 a `"reference": null` o `"isDefault": null` en `POST` y a `"isDefault": null` en `PUT`; Spring los acepta.

## Resueltos

| Ítem | Fecha | Cierre |
|---|---|---|
| Test de que un `ADMIN` recibe 403 sobre la dirección de otro usuario | 2026-12-26 | `6db2552` |
| Desmarcar la dirección default anterior y marcar la nueva en la misma transacción, con la carrera cubierta | 2026-12-26 | `69023ed` (tests de carrera en `4f1746c` y `47918f0`) |
| El `UPDATE` que desmarca la default anterior se ejecuta antes de insertar o actualizar la nueva | 2026-12-26 | `69023ed` |
| Calle y ciudad no vacías validadas en el DTO | 2026-12-26 | `69023ed` |
| La respuesta de direcciones no expone `createdAt` | 2026-12-26 | `69023ed` |
| `ADMIN_EMAIL` se valida con el mismo patrón que el login; un formato inválido detiene el arranque | 2026-12-26 | `fix(users)` en `feat/db-schema` |
| Los emails distinguían mayúsculas (`A@x.com` y `a@x.com` eran dos cuentas) | 2026-12-26 | `0ddc696` |
| La ruta de migraciones en los tests dependía del directorio de trabajo (ahora las aplica Flyway desde el classpath) | 2026-12-26 | `a7d62c4` |
| `BadRequestException` propia, ya con dos usos | 2026-12-26 | `c9dd51b` |
| `UnauthorizedException` propia (usada por `JwtService` y el login) | 2026-12-26 | `e98e43b` |
| Carrera de slug en categorías devolvía 500 | 2026-12-24 | PR #2 (`4a53174`) |
| Actualizaciones perdidas en productos | 2026-12-24 | PR #2 (`6070c85`) |
| `DataIntegrityViolationException` y errores de Spring MVC (406, etc.) caían en 500 | 2026-12-24 | PR #2 (`0e46187`) |
| CUSTOMER recibía 400 en vez de 403 con cuerpo inválido | 2026-12-23 | PR #2 (`bcafe4c`) |

## Descartados

| Ítem | Motivo |
|---|---|
| Locking optimista (`@Version`) en productos | El cliente tendría que enviar la versión; se resolvió con lock pesimista. El otro motivo (Prisma sin columna de versión) ya no aplica: ver la decisión abierta en "Para el cut-over a producción". |
| Cuentas que Express ya vinculó con Google conservan su contraseña | Base nueva y vacía (2026-12-26): no se migran cuentas. |
| `seed.js` falla al crear un usuario con rol `OWNER` | Base nueva y vacía (2026-12-26): los seeds de Express ya no se ejecutan. Lo del frontend sigue abierto. |
