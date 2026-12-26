# Pendientes y deuda técnica

Registro vivo de lo que se difirió a propósito durante la migración. Se revisa al cerrar cada módulo (ver la norma en `CLAUDE.md`, sección "Pendientes"): cada ítem se valida contra el código actual, se marca como resuelto, sigue abierto o se descarta, y se agregan los nuevos que hayan surgido.

**Última revisión:** 2026-12-26, tras cerrar `users + auth`.

## Cómo mantener este archivo

- Un ítem resuelto se mueve a "Resueltos" con la fecha y el commit o PR que lo cerró; no se borra.
- Un ítem descartado se mueve a "Descartados" con el motivo.
- Todo ítem nuevo lleva: qué es, por qué se difirió y en qué etapa debería tratarse.
- Antes de marcar algo como resuelto, comprobarlo en el código o con un test, no de memoria.

## Abiertos

### Para la etapa `orders`
- **Decremento atómico de stock.** `PATCH /products/{id}/stock` fija un valor absoluto (última escritura gana, es lo esperado). Al crear pedidos hay que descontar con `UPDATE ... SET stock = stock - :n WHERE stock >= :n` o con `@Version`, para evitar sobreventa. Hoy el lock pesimista solo protege las escrituras del admin.

### Para el cut-over a producción
- **`sslmode=require` contra Neon.** Nunca se ejercitó la conexión real; los tests usan Testcontainers sin SSL.
- **`JWT_SECRET` de al menos 32 bytes.** El secreto actual de Express puede ser más corto; hay que regenerarlo y avisar de que invalida las sesiones existentes.
- **Orígenes CORS por prefijo.** El match por prefijo (copiado de Express) acepta orígenes parecidos, por ejemplo `https://app.example.com.evil.io`. Decidir si se endurece a coincidencia exacta o se mantiene por paridad.
- **Imagen Docker corre como root.** Añadir usuario sin privilegios en el `Dockerfile`.
- **`.env` no lo lee `spring-boot:run`.** Documentar cómo cargar variables en desarrollo o añadir un mecanismo.
- **Las cuentas que Express ya vinculó con Google conservan su contraseña.** La regla nueva de borrarla solo se aplica al vincular, así que quien pre-registró ese email sigue pudiendo entrar. No se tocaron datos existentes en esta etapa. Revisarlas antes del cut-over.
- **El JWT de quien pre-registró un email sigue valiendo después de que Google vincule la cuenta**, hasta que expira (24 h por defecto). Se difirió porque revocarlo exige una columna nueva en el esquema, que gestiona Prisma. Decidir antes del cut-over.
- **Una coincidencia por email sobrescribe un `googleId` distinto que la cuenta ya tuviera** (igual que Express). Rechazarlo es una decisión de producto, por eso no se cambió. Decidir antes de producción.
- **`/auth/*` no tiene verificación de email, recuperación de contraseña, refresh tokens ni rate limiting.** Queda fuera del alcance de la migración. Decidir antes de producción.
- **`seed.js` y el frontend siguen usando el rol `OWNER`**, que las migraciones eliminaron; `seed.js` fallaría al crear ese usuario. El legacy y el frontend no se modifican en esta migración. Tratar al probar el frontend o preparar datos.
- **`GoogleApiTokenVerifier` nunca ha verificado un token real de Google.** Los tests no pueden emitir uno. Probarlo con el frontend antes de `2.0.0`.

### Calidad y robustez
- **El handler genérico de `ErrorResponse` no loguea los 5xx.** Casos como `MissingPathVariableException` darían 500 con código `INTERNAL_SERVER_ERROR` y mensaje en inglés, sin traza. Loguear en `error` y mapear 500 a `INTERNAL_ERROR` con el mensaje en español.
- **Faltan tests** del 503 (`AsyncRequestTimeoutException`), del header `Allow` en un 405 y de una carrera en `update` de categorías.
- **Tests de concurrencia usan `deleteAll()`** sobre tablas compartidas y tardan unos 30 s cada uno. Cuando existan módulos con FK a productos o categorías, cambiar a limpieza por ids creados.
- **La ruta de migraciones en los tests** (`../legacy-backend-express/prisma/migrations`) asume que el directorio de trabajo es `app/backend`. Resolverla desde la raíz del repo.
- **Imports sin ordenar** en `GlobalExceptionHandler` y nombres totalmente cualificados en algunos tests.
- **Registro informa cualquier `DataIntegrityViolationException` como "El email ya está registrado" y no la loguea**, así que otra violación de restricción quedaría oculta. Se asumió que solo puede ser la carrera por el email. Tratar al endurecer el manejo de errores, antes de producción.
- **Ningún test e2e prueba que el registro ignora `role` e `id` en el cuerpo.** Hoy `RegisterRequest` no tiene esos campos; falta el test que proteja contra una regresión. Añadirlo en la próxima etapa que toque `auth` o antes de producción.
- **El mensaje de una `IOException` al verificar un token de Google se loguea sin sanear.** Un token con JSON malformado podría meter nombres de claves elegidos por el cliente en un `warn` (no valores ni el token). Detectado en la revisión final; tratar antes de producción.

### Diferencias de contrato aceptadas (revisar si el frontend las nota)
- **Ruta desconocida sin token** responde 401; Express respondía 404.
- **Origen CORS rechazado** responde 403 plano.
- **`PUT` sin cambios** no actualiza `updatedAt` (Prisma sí lo haría).
- **`/categories`** no tiene handlers de `DELETE` ni `PATCH`.
- **Los emails distinguen mayúsculas**, como en Express: `A@x.com` y `a@x.com` son dos cuentas. Normalizarlos afectaría a datos existentes; decidir antes de producción.

### Excepciones personalizadas
- Añadir `BadRequestException` cuando haya un segundo uso. En users + auth no apareció ninguno.

## Resueltos

| Ítem | Fecha | Cierre |
|---|---|---|
| `UnauthorizedException` propia (usada por `JwtService` y el login) | 2026-12-26 | `e98e43b` |
| Carrera de slug en categorías devolvía 500 | 2026-12-24 | PR #2 (`4a53174`) |
| Actualizaciones perdidas en productos | 2026-12-24 | PR #2 (`6070c85`) |
| `DataIntegrityViolationException` y errores de Spring MVC (406, etc.) caían en 500 | 2026-12-24 | PR #2 (`0e46187`) |
| CUSTOMER recibía 400 en vez de 403 con cuerpo inválido | 2026-12-23 | PR #2 (`bcafe4c`) |

## Descartados

| Ítem | Motivo |
|---|---|
| Locking optimista (`@Version`) en productos | Prisma no tiene columna de versión y el cliente tendría que enviarla; se resolvió con lock pesimista, sin cambio de esquema. |
