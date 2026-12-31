# Pendientes y deuda técnica

Registro vivo de lo que se difirió a propósito durante la migración. Se revisa al cerrar cada módulo (ver la norma en `CLAUDE.md`, sección "Pendientes"): cada ítem se valida contra el código actual, se marca como resuelto, sigue abierto o se descarta, y se agregan los nuevos que hayan surgido.

**Última revisión:** 2026-12-31, tras corregir la sesión y las dependencias del frontend (frontend `1.1.1`, backend `3.0.2`).

## Cómo mantener este archivo

- Un ítem resuelto se mueve a "Resueltos" con la fecha y el commit o PR que lo cerró; no se borra.
- Un ítem descartado se mueve a "Descartados" con el motivo.
- Todo ítem nuevo lleva: qué es, por qué se difirió y en qué etapa debería tratarse.
- Antes de marcar algo como resuelto, comprobarlo en el código o con un test, no de memoria.

## Abiertos

### Pagos
Surgidos al implementar `payments`.

- **Un cliente todavía puede pagar dos veces el mismo pedido.** `create-preference` rechaza un pedido con un cobro en revisión guardado, pero un checkout abierto antes sigue pudiendo pagarse, y un cobro que no llegó por el webhook ni por la verificación no se conoce. El segundo cobro se reembolsa a mano. Se asumió porque impedirlo del todo depende de Mercado Pago. Revisar al probar en sandbox.
- **Un cobro en revisión que nunca se resuelve retiene el stock** hasta que un `ADMIN` cancele el pedido, y mientras tanto el cliente no puede abrir otro checkout. Se asumió para no cancelar un pedido con dinero en camino. Tratar si se observa en producción.
- **El aviso "Refund needed" puede ser una falsa alarma** si un `ADMIN` marcó el pedido como `PAID` a mano (por ejemplo, por un cobro con importe distinto) y después llega la aprobación de ese mismo cobro: no hay nada que reembolsar. Se difirió porque el log no distingue cómo se pagó el pedido. Comprobar en el panel de Mercado Pago antes de reembolsar.
- **La regla de fecha contra cobros antiguos tiene un margen de 5 minutos:** un cobro real se ignoraría si los relojes difieren más, y uno de un id reutilizado se aceptaría si se creó menos de 5 minutos antes que el pedido. Se asumió porque ninguno de los dos casos es probable. Comprobar la hora del servidor al desplegar.
- **Un cobro aprobado con importe o moneda distintos deja el pedido en `PENDING`.** Se guarda el pago y se registra un `error` en el log una sola vez, cuando el cobro pasa a `APPROVED`; las pasadas siguientes de la tarea de vencimiento consultan el pedido pero no lo cancelan ni vuelven a avisar. Un `ADMIN` tiene que cancelarlo a mano, y un segundo pago exige un reembolso manual. Se asumió porque el importe sale de la preferencia propia, así que es casi imposible. Revisar antes de producción.
- **`verify` responde `APPROVED` en ese mismo caso** aunque el pedido siga en `PENDING`. Se difirió por lo mismo. Tratar junto con el anterior.
- **Huecos en los tests de `payments`:** ningún e2e prueba un `ADMIN` que no es el dueño, ni un usuario ajeno o un id no numérico en `verify`; y ningún test unitario comprueba que `OrderService.list` lea los pagos en una sola consulta. No son fallos conocidos. Tratar al volver a tocar `payments`.
- **Una excepción no comprobada del SDK de Mercado Pago no se convierte en `PaymentGatewayException`** y respondería 500 `INTERNAL_ERROR` en vez de `PAYMENT_ERROR` o `MP_ERROR`. No se ha observado. Revisar al probar en sandbox.
- **La tarea de vencimiento no se puede desactivar en los tests.** No molesta hoy porque la primera pasada llega a los 5 minutos, pero una suite más larga que comparta contexto podría verse afectada. Tratar si aparece un test intermitente o al alargarse la suite.

### Para el cut-over a producción
- **Falta ver llegar solo el aviso de un reembolso, y probar un contracargo y un reembolso parcial.** El 2026-12-28 se devolvió un cobro completo desde Mercado Pago: el aviso automático no había actualizado el cobro unos 7 minutos después; con una notificación simulada desde el panel, el backend leyó el cobro, lo marcó `REFUNDED`, registró el aviso y dejó el pedido en `PAID`. Un contracargo no se sabe provocar con usuarios de prueba. Según el código, un reembolso parcial dejaría el cobro en `APPROVED` sin aviso. El resto del flujo se probó con usuarios de prueba el 2026-12-27 y 28. Revisar antes de producción.
- **Un pedido `PAID` con el cobro `REFUNDED` se puede seguir avanzando** ("En preparación", "Listo", "Entregado"): la etiqueta "Reembolsado" lo destaca (frontend `1.0.1`), pero nada lo impide. Se vio al probar el reembolso (2026-12-28). Es coherente con la decisión de no automatizar reembolsos; tratar al volver a tocar el panel.
- **La tarea de vencimiento corre en todas las instancias.** Es seguro por el bloqueo de la fila, pero repite las consultas a Mercado Pago. Tratar si se despliega más de una instancia.
- **El JWT de quien pre-registró un email sigue valiendo después de que Google vincule la cuenta**, hasta que expira (24 h por defecto). Revocarlo exige una columna nueva; con el esquema en Flyway ya es posible añadirla en una migración. Decidir antes del cut-over.
- **Locking optimista (`@Version`) en productos.** Se descartó cuando el esquema era de Prisma. Ahora una migración Flyway puede añadir la columna, pero el cliente tendría que enviar la versión y eso cambia el contrato. Hoy se usa lock pesimista. Decidir si merece la pena antes de producción.
- **Una coincidencia por email sobrescribe un `googleId` distinto que la cuenta ya tuviera** (igual que Express). Rechazarlo es una decisión de producto, por eso no se cambió. Decidir antes de producción.
- **`/auth/*` no tiene refresh tokens.** El JWT dura 24 h y no se puede revocar. Decidido (2026-12-27): implementarlos en `3.1.0`, después de publicar `3.0.0`. Requiere una migración de Flyway para la tabla de tokens, los endpoints `/auth/refresh` y `/auth/logout`, un token de acceso corto y cambios en el frontend.
- **El límite de peticiones de `/auth/*` está en memoria y usa la dirección de la conexión.** Detrás de un proxy, y puede que detrás de Docker, todos los usuarios comparten un contador; en Render se resuelve con `SERVER_FORWARD_HEADERS_STRATEGY=native` (comprobado, ver "Resueltos"). Además se pierde al reiniciar, no se comparte entre instancias, se vacía entero al llegar a 10 000 contadores, cuenta cada dirección IPv6 por separado, no envía `Retry-After` y el 429 no aparece en OpenAPI. Se asumió para una sola instancia. Tratar si se despliega más de una.
- **`AppProperties.Jwt.toString()` (y por tanto el de `AppProperties`) incluye el secreto del JWT.** Hoy nada lo imprime. Los de `MercadoPagoProperties` y `AdminProperties` ya lo ocultan. Tratar antes de producción.
- **El CI no verifica `render.yaml` y Vercel despliega sin esperar a los checks;** depende de la protección de `main`. Tratar si se publica algo roto.
- **Cancelar un pedido pagado no reembolsa.** El `ADMIN` devuelve el dinero a mano en Mercado Pago. El log solo avisa (`Refund needed`) si consta un cobro aprobado: un pedido marcado `PAID` a mano no deja aviso. El panel ofrece "Cancelar pedido" y avisa de que no reembolsa, y el cliente ve "Reembolso pendiente" si el pago está aprobado; ambas cosas son solo texto.
- **Huecos en los tests del límite de peticiones:** ningún test cubre el preflight `OPTIONS`; la rama por defecto del `switch` aplica el límite de registro a cualquier otra ruta que se añada al interceptor; y las direcciones de prueba de las rutas codificadas salen de `hashCode`, así que podrían coincidir. No son fallos conocidos. Tratar al volver a tocar `auth`.

### Demo desplegada
Surgidos en el primer despliegue (2026-12-31).

- **El arranque en frío tarda unos 3 minutos** (la aplicación tardó 155 s en arrancar en Render free). Además, la base está en `sa-east-1` y el backend en Virginia, lo que añade latencia. Se asumió por usar planes gratuitos; el README lo avisa. Tratar si molesta a quien visita la demo.
- **Un visitante no puede completar el pago sin un comprador de prueba propio.** Se decidió no publicar credenciales. Revisar si la demo debe poder pagarse sin cuenta de Mercado Pago.
- **Spring Security crea un usuario en memoria y escribe su contraseña en el log al arrancar.** No se configura login básico ni de formulario, así que no da acceso, pero ensucia el log. Tratar al volver a tocar la seguridad.
- **Un webhook correcto o con firma inválida no deja ninguna línea en el log,** lo que dificultó diagnosticar la configuración. Tratar al volver a tocar `payments`.

### Calidad y robustez
- **El aviso de arranque en frío puede desaparecer si se vuelve a mostrar unos 200 ms después de cerrarse.** Es cosmético; se vio al revisar el cambio. Tratar al volver a tocar ese aviso.
- **Detalles menores del frontend vistos al revisar la adaptación.** Los botones "Marcar" del panel no se desactivan mientras hay una cancelación en curso; el recuadro de pago del panel dice "Aprobado" en pedidos cancelados; el botón de Google sigue accesible con el teclado durante la espera tras un 429; el error del checkout se queda al cambiar el tipo de entrega o la dirección; y si el stock baja, una línea del carrito que ya no cabe se queda en 1 sin explicación. Se difirieron porque no impiden comprar ni administrar pedidos. Tratar al volver a tocar esas pantallas.
- **Un pedido marcado `PAID` a mano muestra el pago como "Pendiente"** al cliente y en el panel, porque el cambio de estado no toca el cobro. Se vio al probar los pagos (2026-12-27). Tratar al volver a tocar esas pantallas.
- **No se puede editar una dirección desde el frontend:** ninguna pantalla pasa una dirección existente a `AddressForm`, así que el borrado de la referencia no tiene uso todavía. Se difirió porque añadir la pantalla es funcionalidad nueva. Tratar si se añade la edición.
- **El listado de usuarios (`GET /users`) no tiene paginación** (sección 4 de la auditoría). Se difirió porque paginar cambia el contrato que consume el frontend y con el volumen actual no se nota. Tratar antes de producción.
- **El listado de pedidos (`GET /orders`) no tiene paginación.** Se difirió porque paginar cambia el contrato y el panel calcula totales y filtros con la lista completa. Tratar antes de producción, junto con el frontend.
- **`POST /orders` no tiene `Idempotency-Key`:** un reintento o un doble clic crea otro pedido y reserva más stock. El vencimiento de pedidos sin pagar ya libera el stock de los duplicados, pero solo pasado el plazo. Se difirió porque el frontend tendría que enviar la cabecera. Revisar antes de producción.
- **Un importe de pedido superior a 99.999.999,99** (`DECIMAL(10,2)`), con stock suficiente, revierte limpiamente pero responde un 409 genérico. Los límites de líneas y cantidad lo hacen improbable. Tratar al endurecer la validación.
- **Un `addressId` que no es un entero responde el 400 `BAD_REQUEST` general,** no "Direccion invalida" como indica la tabla del diseño de `orders`. Se decidió así para que se comporte como los demás módulos; si se quisiera el mensaje propio, habría que cambiar el DTO o el manejador de errores. Revisar al probar el frontend.
- **Huecos en los tests de `orders`:** el test de repository no comprueba que `takeStock` actualice `updatedAt`; en el cambio de estado solo se comprueba que `updatedAt` no venga vacío; los rechazos al crear un pedido se verifican por mensaje, casi nunca por status y `code`; la tabla unitaria de transiciones no incluye `PAID` a `READY` ni `PREPARING` a `DELIVERED`; ningún test comprueba que se acepten exactamente 20 modificadores ni 100 unidades; y ningún test cubre la edición o el borrado de la dirección a la vez que se crea el pedido (el código usa `UserRepository.lockById`). Son mejoras de precisión, no fallos conocidos. Tratar al volver a tocar `orders`.
- **El handler genérico de `ErrorResponse` no loguea los 5xx.** Casos como `MissingPathVariableException` darían 500 con código `INTERNAL_SERVER_ERROR` y mensaje en inglés, sin traza. Loguear en `error` y mapear 500 a `INTERNAL_ERROR` con el mensaje en español. Se difirió porque ningún endpoint actual provoca esos casos.
- **Faltan tests** del 503 (`AsyncRequestTimeoutException`), del header `Allow` en un 405 y de una carrera en `update` de categorías. Se difirió porque son caminos secundarios: el 503 y el `Allow` los pone Spring, y el `update` se apoya en la misma restricción única que sí se prueba en la creación. Añadirlos antes de producción.
- **Imports sin ordenar** en `GlobalExceptionHandler` y nombres totalmente cualificados en algunos tests. Se difirió porque es solo estilo. Ordenarlos al volver a tocar esos archivos.
- **Registro informa cualquier `DataIntegrityViolationException` como "El email ya está registrado" y no la loguea**, así que otra violación de restricción quedaría oculta. Se asumió que solo puede ser la carrera por el email. Tratar al endurecer el manejo de errores, antes de producción.
- **Ningún test e2e prueba que el registro ignora `role` e `id` en el cuerpo.** Hoy `RegisterRequest` no tiene esos campos; falta el test que proteja contra una regresión. Añadirlo en la próxima etapa que toque `auth` o antes de producción.
- **Los nombres, y la calle y la ciudad de las direcciones, formados solo por espacios Unicode (por ejemplo `U+3000`) pasan la validación Java** y pueden chocar con el `CHECK` de la base, que respondería un 409 genérico en lugar de 400. Es un caso límite. Tratar al endurecer la validación, antes de producción.
- **Falta un test del login con Google que vincule una cuenta cuyo email difiere solo en mayúsculas.** La búsqueda por email está probada, pero no este camino. Se difirió porque el cambio del esquema no tocó la lógica de vinculación. Añadirlo en la próxima etapa que toque `auth`.
- **Los casos antiguos de `SchemaTest` (`rejectsInvalidRows` y los tests sueltos) no comprueban qué restricción falló**, así que una fila podría rechazarse por otra regla. Los casos nuevos sí lo hacen. Se difirió porque los tests pasan y es una mejora de precisión, no un fallo conocido. Unificarlos cuando se vuelva a tocar el esquema.
- **`ProductService.update` comprueba `productType` después de aplicar otros cambios**, lo que puede provocar un `UPDATE` intermedio por auto-flush (la transacción se revierte igual). Se difirió porque no afecta al resultado. Mover la comprobación antes de los setters al volver a tocar el servicio.
- **El mensaje de una `IOException` al verificar un token de Google se loguea sin sanear.** Un token con JSON malformado podría meter nombres de claves elegidos por el cliente en un `warn` (no valores ni el token). Se difirió porque solo llega al log y se detectó en una revisión final, con la etapa ya cerrada; tratar antes de producción.
- **La carrera de edición de direcciones espera a que haya cualquier bloqueo pendiente** (`pg_locks`) y, si falla, no espera al hilo de la petición antes de limpiar. Podría dar resultados confusos si otro test compartiera la base a la vez; hoy no ocurre. Tratar antes de producción.

### Diferencias de contrato aceptadas (revisar si el frontend las nota)
- **Ruta desconocida sin token** responde 401; Express respondía 404.
- **Origen CORS rechazado** responde 403 plano.
- **Endurecimiento:** CORS exige el origen exacto (Express comparaba por prefijo), un pedido tiene límites de líneas, unidades y modificadores, un `ADMIN` puede cancelar un pedido `PAID`, `create-preference` responde 400 con un cobro en revisión y `/auth/*` puede responder 429.
- **`PUT` sin cambios** no actualiza `updatedAt` (Prisma sí lo haría).
- **`/categories`** no tiene handlers de `DELETE` ni `PATCH`.
- **Cambios de contrato del esquema propio:** emails sin distinguir mayúsculas, 400 para `productType` desconocido, `basePrice` negativo y nombres de categoría sin letras ni números, y los modificadores inactivos ya no aparecen en las respuestas de productos. La tabla está en `superpowers/specs/2026-12-26-db-schema-flyway-design.md`, sección "Contrato de la API".
- **Pedidos:** reglas de transición y mensajes nuevos (Express solo impedía retroceder), estado `CANCELLED`, tamaño obligatorio en productos con `hasSizes`, un modificador repetido en la línea se rechaza y `address.isDefault` es siempre `false` dentro de un pedido.
- **Direcciones:** calle o ciudad solo con espacios responde 400, `userId` e `id` en el cuerpo se ignoran y `"reference": null` en `PUT` no cambia nada (Express respondía 400). Express también respondía 400 a `"reference": null` o `"isDefault": null` en `POST` y a `"isDefault": null` en `PUT`; Spring los acepta.
- **Pagos, webhook:** exige firma (401 sin ella), lee `type` y `data.id` de la query y responde 502 o 500 si falla, para que Mercado Pago reintente. Express no comprobaba nada y respondía 200 siempre.
- **Pagos, verificación:** un pedido que ya no está en `PENDING` responde `APPROVED` o su estado (Express devolvía `PAID` para uno pagado); se procesan todos los cobros, no solo el último; `cancelled` es `REJECTED` y `charged_back` es `REFUNDED` (Express los dejaba en `PENDING`).
- **Pagos, efectos sobre el pedido:** un rechazo no repone stock, y solo un cobro aprobado por el total en `PEN` de un pedido en `PENDING` lo pasa a `PAID`. Express reponía stock con cada rechazo y marcaba `PAID` cualquier pedido con un cobro aprobado.
- **Pagos, preferencia:** vence con el pedido, excluye `ticket` y `atm`, no envía `notification_url` y un pedido vencido responde 400. Los errores `PAYMENT_ERROR` y `MP_ERROR` ya no devuelven el mensaje de Mercado Pago.
- **Pagos, datos:** hay una fila por intento (`payment` es la aprobada o la más reciente), los pedidos sin pagar se cancelan solos y los cobros anteriores al pedido se ignoran.

## Decisiones

Tomadas el 2026-12-27; dejan de ser pendientes.

- **No existe el pago en mostrador.** Todo pedido `PENDING` sin pagar vence.
- **Los reembolsos y contracargos no se automatizan.** Un segundo cobro aprobado solo se ve en el panel de Mercado Pago y, si llega el aviso del webhook (o se lee mientras el pedido sigue en `PENDING`), en el log; la verificación y el vencimiento no consultan pedidos que ya salieron de `PENDING`. Un reembolso o contracargo no cambia el pedido, solo se registra en el log, y un contracargo que se gana sigue como `REFUNDED`.
- **La verificación de email y la recuperación de contraseña quedan fuera del alcance.**
- **El catálogo de ejemplo (`db/seed`) se sigue cargando en producción,** porque producción es una demo.
- **Swagger UI queda público en la demo** (2026-12-30).

## Resueltos

| Ítem | Fecha | Cierre |
|---|---|---|
| El frontend cerraba la sesión ante cualquier fallo de red o del servidor; ahora solo si `/auth/me` responde 401 o 404 | 2026-12-31 | Rama `fix/frontend-session-and-deps` |
| El HTML inicial de todas las páginas solo traía el indicador de carga | 2026-12-31 | Rama `fix/frontend-session-and-deps` |
| `next.config.ts` permitía optimizar imágenes de cualquier dominio | 2026-12-31 | Rama `fix/frontend-session-and-deps` |
| Next.js, axios, zod y dependencias indirectas tenían avisos de seguridad (`npm audit`) | 2026-12-31 | Rama `fix/frontend-session-and-deps` |
| El límite de peticiones recibe la IP real de cada visitante detrás del proxy de Render: tras bloquear una red, otra (datos móviles) seguía entrando | 2026-12-31 | Prueba manual en la demo |
| Los nombres de campo de `render.yaml` sin contrastar: el blueprint construyó y desplegó | 2026-12-31 | Primer despliegue |
| `JWT_SECRET` nuevo en producción: lo generó `render.yaml` | 2026-12-31 | Primer despliegue |
| La conexión `sslmode=require` contra Neon no se había ejercitado | 2026-12-31 | Primer despliegue |
| Dos imágenes del catálogo de ejemplo respondían 404 | 2026-12-31 | Migración `V3` del seed, rama `feat/demo-readme` |
| El login del frontend mostraba las cuentas de prueba con sus contraseñas, incluida una `ADMIN`; se quitó el recuadro | 2026-12-30 | `97ad37d` |
| `.env` no lo lee `spring-boot:run`: la forma de cargarlo está documentada en `docs/desarrollo-local.md` | 2026-12-28 | `de5f873` |
| Un reembolso no se distinguía del estado "Pagado" y seguía sumando en "Ingresos confirmados" | 2026-12-28 | `c5ed2e9` |
| `GoogleApiTokenVerifier` no había verificado un token real de Google; el login con Google funciona desde el frontend | 2026-12-27 | Prueba manual |
| `docker compose up` completo ejecutado, con los dos servicios respondiendo en sus puertos | 2026-12-27 | `feat/frontend-spring` |
| El frontend mencionaba el rol `OWNER`, que el backend no emite | 2026-12-27 | `ca7e9f2` |
| La imagen del frontend corría como root, su `.dockerignore` no excluía `.env.production*` y no fijaba `HOSTNAME` | 2026-12-27 | `2f9b26f` |
| Un cliente podía abrir otro checkout con un cobro en revisión guardado; `create-preference` lo rechaza (lo que queda abierto está en "Pagos") | 2026-12-27 | `ee6453a` |
| `MercadoPagoProperties.toString()` incluía el token y el secreto | 2026-12-27 | `058be5a` |
| El match de orígenes CORS por prefijo aceptaba orígenes parecidos | 2026-12-27 | `058be5a` |
| Un decimal en un campo entero se truncaba | 2026-12-27 | `491c663` |
| Un pedido no tenía límite de líneas, unidades ni modificadores | 2026-12-27 | `491c663` |
| `/auth/login`, `/auth/google` y `/auth/register` no tenían límite de peticiones | 2026-12-27 | `b8ec9be` |
| La imagen Docker del backend corría como root | 2026-12-27 | `fd5c860` |
| Un cobro antiguo de Mercado Pago con el mismo `external_reference` (ids que vuelven a empezar en 1) podía pagar un pedido nuevo; los cobros anteriores al pedido se ignoran | 2026-12-27 | `7d60e88` |
| El test del gateway comprueba el mapeo de importe, moneda y fecha de un cobro | 2026-12-27 | `7d60e88` |
| Cada cobro se procesa una sola vez dentro de una transacción, aunque se repitan `verify` y el webhook | 2026-12-27 | `eddea2b`, `821b82f`, `1da2216` |
| Un pago rechazado no repone stock: el pedido sigue en `PENDING` con su reserva | 2026-12-26 | `eddea2b` |
| La aprobación bloquea el pedido y lo pasa a `PAID` solo desde `PENDING`; el cobro de un pedido que ya no lo está se guarda y se registra para reembolso manual | 2026-12-26 | `eddea2b` |
| Vencimiento de pedidos `PENDING` sin pagar | 2026-12-27 | `37992cc`, `0218310` |
| Una fila por intento (`Payment` 1:N) y un solo `payment` en la respuesta: el aprobado o, si no hay, el más reciente | 2026-12-26 | `3328d3c` |
| Un segundo cobro aprobado del mismo pedido: se guarda y se registra en el log; el reembolso es manual | 2026-12-26 | `eddea2b` |
| Al crear un pedido, `addressId` debe ser del usuario y se responde con el error de contrato | 2026-12-26 | `c160018` |
| Stock comprobado y descontado en una sola sentencia dentro de la transacción, sumando las líneas del mismo producto | 2026-12-26 | `83bbc69`, `c160018` |
| El stock se reserva al crear el pedido y se libera solo al cancelarlo | 2026-12-26 | `c160018`, `b2d84f2` |
| Transiciones de estado válidas | 2026-12-26 | `b2d84f2` |
| Tamaño obligatorio con `hasSizes`; rechazo de tamaños de otro producto y de modificadores inactivos o ajenos | 2026-12-26 | `c160018` |
| Cancelación de pedidos `PENDING` (solo `ADMIN`); el vencimiento pasa a `payments` | 2026-12-26 | `b2d84f2` |
| El pedido guarda copias de dirección, producto, tamaño y modificadores, y la respuesta se construye desde ellas | 2026-12-26 | `c160018` |
| La dirección se lee bajo `UserRepository.lockById` al crear el pedido | 2026-12-26 | `c160018` |
| Los tests de concurrencia de `catalog` usaban `deleteAll()` sobre tablas compartidas | 2026-12-26 | `0fc987f` |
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
| `seed.js` falla al crear un usuario con rol `OWNER` | Base nueva y vacía (2026-12-26): los seeds de Express ya no se ejecutan. Lo del frontend se cerró en `ca7e9f2`. |
