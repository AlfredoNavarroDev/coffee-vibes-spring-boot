# Módulos users + auth — Diseño

**Fecha:** 2026-12-26
**Estado:** Aprobado, pendiente de plan de implementación
**Etapa:** 3 de `2026-12-22-spring-boot-migration-design.md`
**Versión objetivo:** `2.0.0-alpha.2`

## Propósito

Migrar registro, login propio, login con Google, perfil y listado de usuarios con
el mismo contrato de API que Express. Referencia:
`app/legacy-backend-express/src/modules/{auth,users}/` y
`prisma/schema.prisma`.

## Contrato

Todos bajo el context path `/api`.

| Endpoint | Acceso | Respuesta correcta |
|---|---|---|
| `POST /auth/register` | público | 201, `{token, user}`, "Registro exitoso" |
| `POST /auth/login` | público | 200, `{token, user}`, "Login exitoso" |
| `POST /auth/google` | público | 200, `{token, user}`, "Login con Google exitoso" |
| `GET /auth/me` | autenticado | 200, perfil |
| `GET /users` | ADMIN | 200, lista de usuarios |

- `user` en `{token, user}`: `id, email, name, role`.
- Perfil: `id, email, name, role, phone, googleId, createdAt`.
- Lista: los campos del perfil más `updatedAt` y `_count: {orders, addresses}`,
  ordenada por `createdAt` descendente.
- Los campos nulos se envían como `null`. `password` no sale en ninguna respuesta.
- Las fechas usan el mismo formato que catalog.

### Validación (400 `VALIDATION_ERROR`, "Datos inválidos")

| Endpoint | Campo | Regla | Mensaje |
|---|---|---|---|
| register | `email` | email con dominio que incluya punto | Email inválido |
| register | `name` | no vacío | Nombre requerido |
| register | `password` | mínimo 6 caracteres | Password debe tener al menos 6 caracteres |
| login | `email` | email con dominio que incluya punto | Email inválido |
| login | `password` | no vacío | Password requerido |
| google | `credential` | no vacío | Credential de Google requerido |

Un campo ausente produce el mismo mensaje que uno inválido. El email no se
normaliza: se guarda y se compara tal como llega, igual que en Express.

## Componentes

- `users/`
  - Entity `User` sobre la tabla existente, y enum `Role` (`CUSTOMER`, `ADMIN`)
    mapeado como enum nativo de PostgreSQL. `createdAt` y `updatedAt` se asignan
    en Java, en UTC.
  - `UserRepository`: `findByEmail`, `findByGoogleId` y el listado con conteos.
    Los conteos salen de una query nativa con dos subconsultas sobre `"Order"` y
    `"Address"`, para no crear entidades de etapas futuras.
  - `UserService` y `UserController` (`GET /users`).
- `auth/`
  - `AuthController` y `AuthService`. `auth` depende de `users`, no al revés.
  - `GoogleTokenVerifier` (interfaz), con una implementación basada en
    `google-api-client`.
  - DTOs de request con Bean Validation y DTOs de respuesta.
- `shared/`
  - `SecurityConfig`: `register`, `login` y `google` públicos; `GET /users`
    exige ADMIN en la cadena de filtros; `/auth/me` exige autenticación.
  - `UnauthorizedException`.
  - Encoder BCrypt que trunca la contraseña a 72 bytes (ver abajo).
  - Propiedad `app.google.client-id` desde `GOOGLE_CLIENT_ID`.

## Flujos y errores

### Registro

Si el email ya existe: 409 `CONFLICT`, "El email ya está registrado". Dos
registros simultáneos con el mismo email dan el mismo 409 al segundo.

### Login

Usuario inexistente, usuario sin contraseña o contraseña errónea: 401
`UNAUTHORIZED`, "Credenciales inválidas".

### Login con Google

Errores:

- `GOOGLE_CLIENT_ID` sin configurar: 500 `GOOGLE_AUTH_NOT_CONFIGURED`,
  "Google Login no está configurado".
- El token no verifica (firma, audiencia, expiración): 401
  `INVALID_GOOGLE_TOKEN`, "No se pudo verificar Google Login".
- El token verifica pero le falta `sub`, `email` o `email_verified`: 401
  `INVALID_GOOGLE_TOKEN`, "Token de Google inválido".

Resolución del usuario, en orden:

1. Buscar por `googleId`.
2. Si no existe, buscar por email. Si existe, enlazar el `googleId` y **borrar la
   contraseña**.
3. Si tampoco existe, crear el usuario. El nombre es el de Google o, si falta, la
   parte local del email.

Si dos primeros logins simultáneos chocan en la restricción única, se vuelve a
leer el usuario en lugar de fallar.

### Perfil

Si el usuario del token ya no existe: 404 `NOT_FOUND`, "Usuario no encontrado".

## Desviaciones deliberadas respecto a Express

### Borrar la contraseña al enlazar Google

`/auth/register` no verifica el email. En Express, un atacante puede registrar el
email de otra persona; cuando esa persona entra con Google, se enlaza a la cuenta
y el atacante conserva el acceso con su contraseña. Borrar la contraseña al
enlazar lo impide sin cambiar endpoints ni JSON.

Consecuencias aceptadas:

- Quien se registró con contraseña y luego usa Google queda solo con Google (no
  existe recuperación de contraseña).
- Un JWT ya emitido sigue valiendo hasta expirar (24 h por defecto).
- Las cuentas enlazadas antes por Express no se modifican.

## Compatibilidad de contraseñas

Los hashes existentes son `$2b$` de Node y `BCrypt` de Spring Security los lee.
Node trunca las contraseñas a 72 bytes y Spring las rechaza, así que el encoder
de `shared` trunca los bytes UTF-8 a 72 antes de generar o comparar.

## Testing

TDD, tres capas:

- **Unit:** `AuthService` y `UserService` con repositorio y verificador mockeados.
- **Integración** (`@DataJpaTest` + Testcontainers): mapeo de `User` y `Role`, y
  los conteos del listado.
- **E2E** (MockMvc): los cinco endpoints, 401 y 403, login con un hash `$2b$`
  generado por Node y contraseñas de más de 72 bytes.

`GoogleTokenVerifier` se mockea en todos los tests de flujo; ninguno llama a
Google.

## Fuera de alcance

- Verificación de email, recuperación de contraseña, refresh tokens y rate
  limiting.
- Edición o borrado de usuarios.
- El rol `OWNER`: el frontend y `seed.js` aún lo mencionan, pero las migraciones
  lo eliminaron. No se toca ni el frontend ni el backend legacy.
