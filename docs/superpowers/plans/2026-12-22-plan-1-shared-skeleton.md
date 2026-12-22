# Plan 1 — Shared Skeleton (Spring Boot migration) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Dejar el esqueleto transversal del backend Spring Boot funcionando: config por profile, `/api/health`, formato de error idéntico a Express, CORS, JWT (emitir/validar) y Spring Security con filtro JWT, más Dockerfile.

**Architecture:** Paquete `com.alfredontdev.coffeevibes.shared`. Todo bajo context path `/api`. Seguridad stateless: `JwtAuthenticationFilter` lee `Authorization: Bearer`, valida con `JwtService` y carga un `AuthenticatedUser` en el `SecurityContext`. Errores de dominio se lanzan como `AppException` y `GlobalExceptionHandler` los serializa como `{success:false,error:{code,message,details?}}`.

**Tech Stack:** Java 21, Spring Boot 4.2.1, Maven, Spring Security, jjwt 0.12.x, springdoc-openapi, JUnit 5 + Mockito + MockMvc, Testcontainers (PostgreSQL).

**Spec:** `docs/superpowers/specs/2026-12-22-spring-boot-migration-design.md` (sección "Orden de migración", etapa 1, e "Infraestructura").

## Global Constraints

- Package base: `com.alfredontdev.coffeevibes`; Java 21; Maven.
- Context path `/api`; puerto 3000 (mismo que Express).
- `GET /api/health` → `{"success":true,"message":"Coffee Vibes API running"}`; controller propio, **no** Actuator para el healthcheck de `docker-compose.yml`.
- Formato de error idéntico a Express: `{"success":false,"error":{"code","message","details?"}}`; validación → 400 `VALIDATION_ERROR` "Datos inválidos" con `details:[{field,message}]`; 401 `UNAUTHORIZED` ("Token no proporcionado" / "Token inválido o expirado"); 403 `FORBIDDEN` "No tienes permisos para esta acción"; 500 `INTERNAL_ERROR` "Error interno del servidor".
- Claims del JWT: `id` (Integer), `email`, `role` (`CUSTOMER`/`ADMIN`). Algoritmo HS256 con `JWT_SECRET`. Expiración `JWT_EXPIRES_IN` (default `24h`).
- CORS: orígenes desde `CORS_ORIGIN` (coma-separados, default `http://localhost:3000`), match por **prefijo** (`origin.startsWith`), `allowCredentials=true`, requests sin Origin permitidos.
- Env vars: `DATABASE_URL` se separa en `DB_URL`/`DB_USER`/`DB_PASSWORD` para el datasource; `JWT_SECRET`, `JWT_EXPIRES_IN`, `MP_ACCESS_TOKEN`, `MP_PUBLIC_KEY`, `GOOGLE_CLIENT_ID`, `CORS_ORIGIN`, `FRONTEND_URL`, `BACKEND_URL`.
- Swagger UI en `/api-docs` (path completo `/api/api-docs` por context path; ver Task 6 sobre el compromiso).
- El esquema de DB lo gestiona Prisma (Neon existente): **sin Flyway**, `ddl-auto=validate`.
- El frontend no se modifica. `legacy-backend-express/` no se toca.

> **Aviso Spring Boot 4:** los paquetes de test slices y Jackson cambiaron respecto a Boot 3 (Jackson 3 = `tools.jackson.*`; `@AutoConfigureMockMvc` vive en `org.springframework.boot.webmvc.test.autoconfigure`). Si un import de este plan no compila, buscar el equivalente en el jar del starter de test correspondiente antes de improvisar; no cambiar el diseño.

---

## File Structure

```
app/backend/
├── Dockerfile                                   (Task 8)
├── pom.xml                                      (Task 1)
└── src/
    ├── main/
    │   ├── java/com/alfredontdev/coffeevibes/shared/
    │   │   ├── config/AppProperties.java        (Task 1)  props tipadas jwt/cors
    │   │   ├── config/CorsConfig.java           (Task 5)
    │   │   ├── config/OpenApiConfig.java        (Task 6)
    │   │   ├── error/AppException.java          (Task 2)
    │   │   ├── error/ErrorResponse.java         (Task 2)
    │   │   ├── error/GlobalExceptionHandler.java(Task 2)
    │   │   ├── health/HealthController.java     (Task 3)
    │   │   └── security/
    │   │       ├── AuthenticatedUser.java       (Task 4)
    │   │       ├── JwtService.java              (Task 4)
    │   │       ├── JwtAuthenticationFilter.java (Task 5)
    │   │       ├── SecurityErrorHandlers.java   (Task 5)  401/403 JSON
    │   │       └── SecurityConfig.java          (Task 5)
    │   └── resources/
    │       ├── application.yml                  (Task 1, reemplaza .properties)
    │       ├── application-dev.yml              (Task 1)
    │       └── application-prod.yml             (Task 1)
    └── test/java/com/alfredontdev/coffeevibes/shared/
        ├── error/GlobalExceptionHandlerTest.java
        ├── health/HealthControllerE2ETest.java
        ├── security/JwtServiceTest.java
        ├── security/SecurityE2ETest.java
        └── support/PostgresTestContainerConfig.java
```

---

### Task 1: Dependencias, config por profile y propiedades tipadas

**Files:**
- Modify: `app/backend/pom.xml`
- Delete: `app/backend/src/main/resources/application.properties`
- Create: `app/backend/src/main/resources/application.yml`, `application-dev.yml`, `application-prod.yml`
- Create: `app/backend/src/main/java/com/alfredontdev/coffeevibes/shared/config/AppProperties.java`
- Modify: `app/backend/src/main/java/com/alfredontdev/coffeevibes/CoffeeVibesBackendApplication.java`
- Test: `app/backend/src/test/java/com/alfredontdev/coffeevibes/shared/config/AppPropertiesTest.java`

**Interfaces:**
- Produces: `AppProperties` (`@ConfigurationProperties("app")`, record) con:
  `Jwt jwt` (`String secret`, `Duration expiresIn`), `List<String> corsOrigins`. Accesibles como `props.jwt().secret()`, `props.jwt().expiresIn()`, `props.corsOrigins()`.

- [ ] **Step 1: Agregar dependencias al pom.xml**

Dentro de `<dependencies>` agregar (versiones de springdoc/jjwt/testcontainers: usar la última estable compatible con Boot 4; si `springdoc` 3.x es la línea para Boot 4, usar esa — verificar en Maven Central):

```xml
<dependency>
  <groupId>io.jsonwebtoken</groupId>
  <artifactId>jjwt-api</artifactId>
  <version>0.12.6</version>
</dependency>
<dependency>
  <groupId>io.jsonwebtoken</groupId>
  <artifactId>jjwt-impl</artifactId>
  <version>0.12.6</version>
  <scope>runtime</scope>
</dependency>
<dependency>
  <groupId>io.jsonwebtoken</groupId>
  <artifactId>jjwt-jackson</artifactId>
  <version>0.12.6</version>
  <scope>runtime</scope>
</dependency>
<dependency>
  <groupId>org.springdoc</groupId>
  <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
  <version>3.0.0</version>
</dependency>
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-testcontainers</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>org.testcontainers</groupId>
  <artifactId>testcontainers-postgresql</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>org.testcontainers</groupId>
  <artifactId>testcontainers-junit-jupiter</artifactId>
  <scope>test</scope>
</dependency>
```

No agregar aún `google-api-client` ni `mercadopago` (YAGNI: etapas 3 y 6).

- [ ] **Step 2: Verificar que resuelve**

Run (desde `app/backend`): `./mvnw -q dependency:resolve`
Expected: BUILD SUCCESS. Si falla por versión, ajustar versión; no seguir con deps sin resolver.

- [ ] **Step 3: Escribir test de propiedades (falla)**

```java
package com.alfredontdev.coffeevibes.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AppPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Cfg.class);

    @EnableConfigurationProperties(AppProperties.class)
    static class Cfg {}

    @Test
    void bindsJwtAndSplitsCorsOrigins() {
        runner.withPropertyValues(
                "app.jwt.secret=0123456789012345678901234567890123456789",
                "app.jwt.expires-in=24h",
                "app.cors-origins=http://a.com, http://b.com")
            .run(ctx -> {
                AppProperties p = ctx.getBean(AppProperties.class);
                assertThat(p.jwt().expiresIn()).isEqualTo(Duration.ofHours(24));
                assertThat(p.jwt().secret()).hasSize(40);
                assertThat(p.corsOrigins()).isEqualTo(List.of("http://a.com", "http://b.com"));
            });
    }
}
```

- [ ] **Step 4: Run — debe fallar**

Run: `./mvnw -q test -Dtest=AppPropertiesTest`
Expected: FAIL (compilación: `AppProperties` no existe).

- [ ] **Step 5: Implementar AppProperties**

```java
package com.alfredontdev.coffeevibes.shared.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Jwt jwt, List<String> corsOrigins) {

    public record Jwt(String secret, Duration expiresIn) {}
}
```

En `CoffeeVibesBackendApplication` agregar `@ConfigurationPropertiesScan` sobre la clase.

- [ ] **Step 6: Reemplazar properties por YAML**

Borrar `application.properties`. Crear `application.yml`:

```yaml
spring:
  application:
    name: coffee-vibes-backend
  datasource:
    url: ${DB_URL:jdbc:postgresql://localhost:5432/coffeevibes}
    username: ${DB_USER:postgres}
    password: ${DB_PASSWORD:postgres}
  jpa:
    hibernate:
      ddl-auto: validate
    open-in-view: false
  profiles:
    default: dev

server:
  port: ${PORT:3000}
  servlet:
    context-path: /api

app:
  jwt:
    secret: ${JWT_SECRET:}
    expires-in: ${JWT_EXPIRES_IN:24h}
  cors-origins: ${CORS_ORIGIN:http://localhost:3000}
```

`application-dev.yml`:

```yaml
spring:
  jpa:
    show-sql: false
logging:
  level:
    com.alfredontdev.coffeevibes: DEBUG
app:
  jwt:
    secret: ${JWT_SECRET:dev-only-secret-change-me-dev-only-secret-change-me}
```

`application-prod.yml`:

```yaml
logging:
  level:
    root: INFO
```

En prod `JWT_SECRET` vacío debe hacer fallar el arranque: se valida en Task 4 (`JwtService` constructor).

- [ ] **Step 7: Run — debe pasar**

Run: `./mvnw -q test -Dtest=AppPropertiesTest`
Expected: PASS.

- [ ] **Step 8: Commit**

```bash
git add app/backend/pom.xml app/backend/src
git commit -m "feat(shared): add dependencies, profile-based yml config and typed AppProperties"
```

---

### Task 2: Excepciones y GlobalExceptionHandler

**Files:**
- Create: `shared/error/AppException.java`, `shared/error/ErrorResponse.java`, `shared/error/GlobalExceptionHandler.java`
- Test: `src/test/.../shared/error/GlobalExceptionHandlerTest.java`

**Interfaces:**
- Produces:
  - `AppException extends RuntimeException`: `AppException(HttpStatus status, String code, String message)`, `AppException(HttpStatus status, String code, String message, List<ErrorResponse.Detail> details)`; getters `status()`, `code()`, `details()`.
  - `ErrorResponse` record: `boolean success`, `Body error`; `Body(String code, String message, List<Detail> details)` con `@JsonInclude(NON_NULL)` en `details`; `Detail(String field, String message)`; fábrica `ErrorResponse.of(code, message, details)`.
  - `GlobalExceptionHandler` (`@RestControllerAdvice`).

- [ ] **Step 1: Test que falla**

```java
package com.alfredontdev.coffeevibes.shared.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

    record Body(@NotBlank(message = "El nombre es requerido") String name) {}

    @RestController
    static class Probe {
        @GetMapping("/app")
        void app() { throw new AppException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No existe"); }

        @GetMapping("/boom")
        void boom() { throw new IllegalStateException("secreto interno"); }

        @PostMapping("/val")
        void val(@Valid @RequestBody Body b) {}
    }

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new Probe())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void appExceptionUsesItsStatusAndCode() throws Exception {
        mvc.perform(get("/app"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error.code").value("NOT_FOUND"))
            .andExpect(jsonPath("$.error.message").value("No existe"))
            .andExpect(jsonPath("$.error.details").doesNotExist());
    }

    @Test
    void validationFailureIs400WithFieldDetails() throws Exception {
        mvc.perform(post("/val").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.message").value("Datos inválidos"))
            .andExpect(jsonPath("$.error.details[0].field").value("name"))
            .andExpect(jsonPath("$.error.details[0].message").value("El nombre es requerido"));
    }

    @Test
    void unexpectedErrorIs500WithoutLeakingMessage() throws Exception {
        mvc.perform(get("/boom"))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"))
            .andExpect(jsonPath("$.error.message").value("Error interno del servidor"));
    }
}
```

- [ ] **Step 2: Run — falla**

Run: `./mvnw -q test -Dtest=GlobalExceptionHandlerTest`
Expected: FAIL (compilación, clases inexistentes).

- [ ] **Step 3: Implementar**

```java
package com.alfredontdev.coffeevibes.shared.error;

import java.util.List;
import org.springframework.http.HttpStatus;

public class AppException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final List<ErrorResponse.Detail> details;

    public AppException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    public AppException(HttpStatus status, String code, String message, List<ErrorResponse.Detail> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
    public List<ErrorResponse.Detail> details() { return details; }
}
```

```java
package com.alfredontdev.coffeevibes.shared.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

public record ErrorResponse(boolean success, Body error) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Body(String code, String message, List<Detail> details) {}

    public record Detail(String field, String message) {}

    public static ErrorResponse of(String code, String message, List<Detail> details) {
        return new ErrorResponse(false, new Body(code, message, details));
    }
}
```

> Boot 4 usa Jackson 3: si `com.fasterxml.jackson.annotation.JsonInclude` no resuelve, usar `tools.jackson.annotation`?? — **no**: las anotaciones siguen en `com.fasterxml.jackson.annotation` en Jackson 3. Solo databind/core se movió a `tools.jackson`.

```java
package com.alfredontdev.coffeevibes.shared.error;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AppException.class)
    ResponseEntity<ErrorResponse> handleApp(AppException e) {
        return ResponseEntity.status(e.status())
                .body(ErrorResponse.of(e.code(), e.getMessage(), e.details()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException e) {
        List<ErrorResponse.Detail> details = e.getBindingResult().getFieldErrors().stream()
                .map(fe -> new ErrorResponse.Detail(fe.getField(), fe.getDefaultMessage()))
                .toList();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of("VALIDATION_ERROR", "Datos inválidos", details));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> handleUnexpected(Exception e) {
        log.error("Unhandled exception", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ErrorResponse.of("INTERNAL_ERROR", "Error interno del servidor", null));
    }
}
```

- [ ] **Step 4: Run — pasa**

Run: `./mvnw -q test -Dtest=GlobalExceptionHandlerTest`
Expected: PASS (3 tests).

- [ ] **Step 5: Commit**

```bash
git add app/backend/src
git commit -m "feat(shared): add AppException and GlobalExceptionHandler with Express-compatible error format"
```

---

### Task 3: Soporte de tests con Postgres y endpoint /api/health

**Files:**
- Create: `src/test/.../shared/support/PostgresTestContainerConfig.java`
- Create: `shared/health/HealthController.java`
- Test: `src/test/.../shared/health/HealthControllerE2ETest.java`

**Interfaces:**
- Produces: `PostgresTestContainerConfig` (`@TestConfiguration(proxyBeanMethods=false)` con `@Bean @ServiceConnection PostgreSQLContainer`) — se importa con `@Import(PostgresTestContainerConfig.class)` en todo test `@SpringBootTest`. `HealthController` → `GET /health` (el `/api` lo da el context path).

> Requisito: Docker corriendo para los tests con Testcontainers.

- [ ] **Step 1: Config de contenedor**

```java
package com.alfredontdev.coffeevibes.shared.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;

@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestContainerConfig {

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgres() {
        return new PostgreSQLContainer<>("postgres:16-alpine");
    }
}
```

Nota: sin entities todavía, `ddl-auto=validate` no valida nada; los tests arrancan igual. Si en Boot 4 la clase es `org.testcontainers.postgresql.PostgreSQLContainer` (módulo nuevo `testcontainers-postgresql`), ajustar el import.

- [ ] **Step 2: Test E2E que falla**

```java
package com.alfredontdev.coffeevibes.shared.health;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestContainerConfig.class)
@ActiveProfiles("dev")
class HealthControllerE2ETest {

    @Autowired MockMvc mvc;

    @Test
    void healthIsPublicAndMatchesExpressContract() throws Exception {
        mvc.perform(get("/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Coffee Vibes API running"));
    }
}
```

> MockMvc ignora el context path; por eso la URL de test es `/health`.

- [ ] **Step 3: Run — falla (401 por Security por defecto o 404)**

Run: `./mvnw -q test -Dtest=HealthControllerE2ETest`
Expected: FAIL (404/401).

- [ ] **Step 4: Implementar**

```java
package com.alfredontdev.coffeevibes.shared.health;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("success", true, "message", "Coffee Vibes API running");
    }
}
```

La seguridad aún es la de por defecto (401); el paso pasa recién con Task 5. Para este task, agregar **temporalmente** nada: el test de health se considera verde al final de Task 5. Marcar el test con `@Disabled("enabled in Task 5")` ahora y quitar el `@Disabled` en Task 5, Step 6.

- [ ] **Step 5: Commit**

```bash
git add app/backend/src
git commit -m "feat(shared): add HealthController and Testcontainers postgres test support"
```

---

### Task 4: JwtService y AuthenticatedUser

**Files:**
- Create: `shared/security/AuthenticatedUser.java`, `shared/security/JwtService.java`
- Test: `src/test/.../shared/security/JwtServiceTest.java`

**Interfaces:**
- Consumes: `AppProperties.Jwt` (Task 1).
- Produces:
  - `record AuthenticatedUser(Integer id, String email, String role)`.
  - `JwtService(AppProperties props)`: lanza `IllegalStateException` si el secret tiene < 32 bytes.
  - `String generateToken(Integer id, String email, String role)`.
  - `AuthenticatedUser parse(String token)`: lanza `AppException(401, "UNAUTHORIZED", "Token inválido o expirado")` ante firma mala, expirado o malformado.

- [ ] **Step 1: Tests que fallan**

```java
package com.alfredontdev.coffeevibes.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alfredontdev.coffeevibes.shared.config.AppProperties;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private static final String SECRET = "0123456789012345678901234567890123456789";

    private JwtService service(String secret, Duration ttl) {
        return new JwtService(new AppProperties(new AppProperties.Jwt(secret, ttl), List.of()));
    }

    @Test
    void roundTripPreservesClaims() {
        JwtService s = service(SECRET, Duration.ofHours(1));
        String token = s.generateToken(7, "a@b.com", "ADMIN");
        AuthenticatedUser u = s.parse(token);
        assertThat(u).isEqualTo(new AuthenticatedUser(7, "a@b.com", "ADMIN"));
    }

    @Test
    void expiredTokenIsRejected() {
        JwtService s = service(SECRET, Duration.ofSeconds(-1));
        String token = s.generateToken(1, "a@b.com", "CUSTOMER");
        assertThatThrownBy(() -> s.parse(token))
            .isInstanceOf(AppException.class)
            .hasMessage("Token inválido o expirado");
    }

    @Test
    void tokenSignedWithOtherSecretIsRejected() {
        String token = service("ZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZ", Duration.ofHours(1))
                .generateToken(1, "a@b.com", "CUSTOMER");
        assertThatThrownBy(() -> service(SECRET, Duration.ofHours(1)).parse(token))
            .isInstanceOf(AppException.class);
    }

    @Test
    void garbageTokenIsRejected() {
        assertThatThrownBy(() -> service(SECRET, Duration.ofHours(1)).parse("no.es.jwt"))
            .isInstanceOf(AppException.class);
    }

    @Test
    void shortSecretFailsFast() {
        assertThatThrownBy(() -> service("corto", Duration.ofHours(1)))
            .isInstanceOf(IllegalStateException.class);
    }
}
```

- [ ] **Step 2: Run — falla**

Run: `./mvnw -q test -Dtest=JwtServiceTest`
Expected: FAIL (compilación).

- [ ] **Step 3: Implementar**

```java
package com.alfredontdev.coffeevibes.shared.security;

public record AuthenticatedUser(Integer id, String email, String role) {}
```

```java
package com.alfredontdev.coffeevibes.shared.security;

import com.alfredontdev.coffeevibes.shared.config.AppProperties;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private final SecretKey key;
    private final Duration expiresIn;

    public JwtService(AppProperties props) {
        byte[] bytes = props.jwt().secret() == null
                ? new byte[0] : props.jwt().secret().getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET debe tener al menos 32 bytes");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.expiresIn = props.jwt().expiresIn();
    }

    public String generateToken(Integer id, String email, String role) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .claim("id", id)
                .claim("email", email)
                .claim("role", role)
                .issuedAt(new Date(now))
                .expiration(new Date(now + expiresIn.toMillis()))
                .signWith(key)
                .compact();
    }

    public AuthenticatedUser parse(String token) {
        try {
            Claims c = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            return new AuthenticatedUser(c.get("id", Integer.class), c.get("email", String.class),
                    c.get("role", String.class));
        } catch (JwtException | IllegalArgumentException e) {
            throw new AppException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Token inválido o expirado");
        }
    }
}
```

- [ ] **Step 4: Run — pasa**

Run: `./mvnw -q test -Dtest=JwtServiceTest`
Expected: PASS (5 tests).

- [ ] **Step 5: Commit**

```bash
git add app/backend/src
git commit -m "feat(shared): add JwtService with Express-compatible claims"
```

---

### Task 5: SecurityConfig, filtro JWT, CORS y respuestas 401/403

**Files:**
- Create: `shared/security/JwtAuthenticationFilter.java`, `shared/security/SecurityErrorHandlers.java`, `shared/security/SecurityConfig.java`, `shared/config/CorsConfig.java`
- Modify: `HealthControllerE2ETest` (quitar `@Disabled`)
- Test: `src/test/.../shared/security/SecurityE2ETest.java`

**Interfaces:**
- Consumes: `JwtService.parse`, `AuthenticatedUser`, `AppProperties.corsOrigins()`, `ErrorResponse.of`.
- Produces: rutas públicas: `/health`, `/api-docs/**`, `/swagger-ui/**`, `/v3/api-docs/**`. Todo lo demás exige token por defecto (los módulos futuros afinan con `@PreAuthorize("hasRole('ADMIN')")`; `@EnableMethodSecurity` activo). Authority = `ROLE_` + role. `principal` en el `Authentication` es `AuthenticatedUser`.

> Nota de contrato: en Express, `GET /api/products` y `/api/categories` son públicos y otras rutas no. Las rutas públicas de dominio se agregan en cada módulo (catalog añadirá su matcher). Aquí solo van las de infraestructura.

- [ ] **Step 1: Test que falla**

Ruta de prueba `GET /secure-probe` protegida y `GET /admin-probe` con `@PreAuthorize`: definirlas como `@TestConfiguration` con un `@RestController` interno.

```java
package com.alfredontdev.coffeevibes.shared.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import({PostgresTestContainerConfig.class, SecurityE2ETest.Probes.class})
class SecurityE2ETest {

    @TestConfiguration
    static class Probes {
        @RestController
        static class ProbeController {
            @GetMapping("/secure-probe")
            String secure() { return "ok"; }

            @GetMapping("/admin-probe")
            @PreAuthorize("hasRole('ADMIN')")
            String admin() { return "admin"; }
        }
        @org.springframework.context.annotation.Bean
        ProbeController probeController() { return new ProbeController(); }
    }

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;

    private String bearer(String role) {
        return "Bearer " + jwt.generateToken(1, "u@x.com", role);
    }

    @Test
    void missingTokenIs401WithExpressMessage() throws Exception {
        mvc.perform(get("/secure-probe"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"))
            .andExpect(jsonPath("$.error.message").value("Token no proporcionado"));
    }

    @Test
    void invalidTokenIs401() throws Exception {
        mvc.perform(get("/secure-probe").header("Authorization", "Bearer basura"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.message").value("Token inválido o expirado"));
    }

    @Test
    void validTokenPasses() throws Exception {
        mvc.perform(get("/secure-probe").header("Authorization", bearer("CUSTOMER")))
            .andExpect(status().isOk());
    }

    @Test
    void customerOnAdminRouteIs403() throws Exception {
        mvc.perform(get("/admin-probe").header("Authorization", bearer("CUSTOMER")))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
            .andExpect(jsonPath("$.error.message").value("No tienes permisos para esta acción"));
    }

    @Test
    void adminOnAdminRouteIs200() throws Exception {
        mvc.perform(get("/admin-probe").header("Authorization", bearer("ADMIN")))
            .andExpect(status().isOk());
    }

    @Test
    void corsAllowsConfiguredOriginPrefixWithCredentials() throws Exception {
        mvc.perform(options("/secure-probe")
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "GET"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
            .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test
    void corsRejectsUnknownOrigin() throws Exception {
        mvc.perform(options("/secure-probe")
                .header("Origin", "http://evil.com")
                .header("Access-Control-Request-Method", "GET"))
            .andExpect(status().isForbidden());
    }
}
```

- [ ] **Step 2: Run — falla**

Run: `./mvnw -q test -Dtest=SecurityE2ETest`
Expected: FAIL.

- [ ] **Step 3: Implementar handlers 401/403**

```java
package com.alfredontdev.coffeevibes.shared.security;

import com.alfredontdev.coffeevibes.shared.error.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class SecurityErrorHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    /** Atributo con el mensaje específico puesto por el filtro JWT. */
    public static final String MESSAGE_ATTR = "auth.error.message";

    private final ObjectMapper mapper;

    public SecurityErrorHandlers(ObjectMapper mapper) { this.mapper = mapper; }

    @Override
    public void commence(HttpServletRequest req, HttpServletResponse res, AuthenticationException ex)
            throws IOException {
        Object msg = req.getAttribute(MESSAGE_ATTR);
        write(res, 401, "UNAUTHORIZED", msg != null ? msg.toString() : "Token no proporcionado");
    }

    @Override
    public void handle(HttpServletRequest req, HttpServletResponse res,
                       org.springframework.security.access.AccessDeniedException ex) throws IOException {
        write(res, 403, "FORBIDDEN", "No tienes permisos para esta acción");
    }

    private void write(HttpServletResponse res, int status, String code, String message) throws IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        mapper.writeValue(res.getOutputStream(), ErrorResponse.of(code, message, null));
    }
}
```

> `ObjectMapper` en Boot 4 es `tools.jackson.databind.ObjectMapper` (JsonMapper bean). Si aparece solo `com.fasterxml...ObjectMapper`, usar el bean que exponga el contexto.

- [ ] **Step 4: Implementar filtro**

```java
package com.alfredontdev.coffeevibes.shared.security;

import com.alfredontdev.coffeevibes.shared.error.AppException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwt;

    public JwtAuthenticationFilter(JwtService jwt) { this.jwt = jwt; }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String header = req.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            try {
                AuthenticatedUser user = jwt.parse(header.substring(7));
                var auth = new UsernamePasswordAuthenticationToken(user, null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + user.role())));
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (AppException e) {
                req.setAttribute(SecurityErrorHandlers.MESSAGE_ATTR, e.getMessage());
            }
        }
        chain.doFilter(req, res);
    }
}
```

- [ ] **Step 5: Implementar CORS y SecurityConfig**

```java
package com.alfredontdev.coffeevibes.shared.config;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class CorsConfig {

    @Bean
    CorsConfigurationSource corsConfigurationSource(AppProperties props) {
        CorsConfiguration cfg = new CorsConfiguration();
        // Express usaba origin.startsWith(allowed): patrón con comodín al final.
        cfg.setAllowedOriginPatterns(props.corsOrigins().stream().map(o -> o + "*").toList());
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("*"));
        cfg.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource src = new UrlBasedCorsConfigurationSource();
        src.registerCorsConfiguration("/**", cfg);
        return src;
    }
}
```

```java
package com.alfredontdev.coffeevibes.shared.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, JwtAuthenticationFilter jwtFilter,
                                    SecurityErrorHandlers errors) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .cors(Customizer.withDefaults())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(e -> e.authenticationEntryPoint(errors).accessDeniedHandler(errors))
            .authorizeHttpRequests(a -> a
                .requestMatchers("/health", "/api-docs/**", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                .anyRequest().authenticated())
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
}
```

Los `AccessDeniedException` lanzados por `@PreAuthorize` en el controller llegan al `GlobalExceptionHandler` (cae en `Exception` → 500). **Agregar** a `GlobalExceptionHandler` antes del handler genérico:

```java
@ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
ResponseEntity<ErrorResponse> handleDenied(org.springframework.security.access.AccessDeniedException e) {
    return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(ErrorResponse.of("FORBIDDEN", "No tienes permisos para esta acción", null));
}
```

- [ ] **Step 6: Run — pasa; reactivar health**

Quitar `@Disabled` de `HealthControllerE2ETest`.

Run: `./mvnw -q test`
Expected: PASS (todos: AppProperties, GlobalExceptionHandler, Health, JwtService, Security).

- [ ] **Step 7: Commit**

```bash
git add app/backend/src
git commit -m "feat(shared): add stateless security with JWT filter, CORS and JSON 401/403"
```

---

### Task 6: Swagger / OpenAPI

**Files:**
- Create: `shared/config/OpenApiConfig.java`
- Modify: `application.yml`
- Test: agregar caso a `HealthControllerE2ETest`? No: crear `OpenApiE2ETest.java` en `shared/config/`

**Interfaces:**
- Produces: Swagger UI accesible sin token; OpenAPI JSON en `/api-docs` (config `springdoc.api-docs.path=/api-docs`), UI en `/swagger-ui.html`. Con context path, URL pública: `/api/api-docs`. **Compromiso:** Express servía la UI en `/api-docs` (sin `/api`); no es parte del contrato consumido por el frontend, así que se acepta el prefijo `/api`.

- [ ] **Step 1: Test que falla**

```java
package com.alfredontdev.coffeevibes.shared.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class OpenApiE2ETest {

    @Autowired MockMvc mvc;

    @Test
    void apiDocsArePublicAndDescribeTheApi() throws Exception {
        mvc.perform(get("/api-docs"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.info.title").value("Coffee Vibes API"));
    }
}
```

- [ ] **Step 2: Run — falla**

Run: `./mvnw -q test -Dtest=OpenApiE2ETest`
Expected: FAIL.

- [ ] **Step 3: Implementar**

```java
package com.alfredontdev.coffeevibes.shared.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI coffeeVibesOpenApi() {
        return new OpenAPI()
            .info(new Info().title("Coffee Vibes API").version("1.0.0"))
            .components(new Components().addSecuritySchemes("bearerAuth",
                new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
            .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }
}
```

Agregar a `application.yml`:

```yaml
springdoc:
  api-docs:
    path: /api-docs
```

- [ ] **Step 4: Run — pasa**

Run: `./mvnw -q test -Dtest=OpenApiE2ETest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/backend/src
git commit -m "feat(shared): add springdoc OpenAPI with bearer auth scheme"
```

---

### Task 7: Arranque real contra la DB y env de ejemplo

**Files:**
- Create: `app/backend/.env.example`
- Modify: `app/backend/.gitignore` (agregar `.env`)

**Interfaces:** ninguna nueva.

- [ ] **Step 1: .env.example**

```
# Server
PORT=3000

# Database (formato JDBC; Neon requiere sslmode=require)
DB_URL=jdbc:postgresql://HOST:5432/DBNAME?sslmode=require
DB_USER=
DB_PASSWORD=

# Auth
JWT_SECRET=
JWT_EXPIRES_IN=24h

# Mercado Pago
MP_ACCESS_TOKEN=
MP_PUBLIC_KEY=

# Google
GOOGLE_CLIENT_ID=

# URLs
FRONTEND_URL=http://localhost:3001
BACKEND_URL=http://localhost:3000
CORS_ORIGIN=http://localhost:3001
```

Nota: `DATABASE_URL` de Express (`postgresql://user:pass@host/db`) **no** sirve tal cual para JDBC; hay que separar host/db/user/pass.

- [ ] **Step 2: Agregar `.env` a `.gitignore`** (si no está).

- [ ] **Step 3: Arrancar manualmente**

Con las env vars reales exportadas:
Run: `./mvnw spring-boot:run`
Expected: log `Started CoffeeVibesBackendApplication`; `curl http://localhost:3000/api/health` → `{"success":true,"message":"Coffee Vibes API running"}`; `curl -i http://localhost:3000/api/loquesea` → 401 JSON.

- [ ] **Step 4: Commit**

```bash
git add app/backend/.env.example app/backend/.gitignore
git commit -m "chore(shared): add env example and ignore .env"
```

---

### Task 8: Dockerfile multi-stage

**Files:**
- Create: `app/backend/Dockerfile`, `app/backend/.dockerignore`

**Interfaces:** imagen escucha en 3000; `docker-compose.yml` sin cambios. Healthcheck del compose usa `wget` → la imagen runtime debe tenerlo.

- [ ] **Step 1: .dockerignore**

```
target
.mvn/wrapper/maven-wrapper.jar
.env
HELP.md
```

- [ ] **Step 2: Dockerfile**

```dockerfile
FROM eclipse-temurin:21-jdk AS builder
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -q dependency:go-offline
COPY src ./src
RUN ./mvnw -q -DskipTests package

FROM eclipse-temurin:21-jre-alpine AS runner
WORKDIR /app
COPY --from=builder /build/target/*.jar app.jar
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 3000
ENTRYPOINT ["java", "-jar", "app.jar"]
```

Alpine incluye `wget` (busybox), por lo que el healthcheck del compose funciona.

- [ ] **Step 3: Build y verificación**

Run: `docker build -t coffee-vibes-backend app/backend`
Expected: build OK.
Run: `docker run --rm -p 3000:3000 --env-file app/backend/.env -e JWT_SECRET=<32+ chars> coffee-vibes-backend`
Expected: arranca; `curl localhost:3000/api/health` OK.

- [ ] **Step 4: Commit**

```bash
git add app/backend/Dockerfile app/backend/.dockerignore
git commit -m "feat(shared): add multi-stage Dockerfile for Spring Boot backend"
```

---

## Self-Review

- **Cobertura del spec, etapa 1:** SecurityConfig ✔ (T5), filtro JWT ✔ (T5), GlobalExceptionHandler ✔ (T2), `/api/health` ✔ (T3), conexión Postgres ✔ (T1/T7), `application.yml` por profile ✔ (T1), Swagger ✔ (T6), CORS ✔ (T5), Dockerfile ✔ (T8), Testcontainers ✔ (T3). Fuera de este plan (etapas posteriores): `google-api-client`, `mercadopago`, módulos de dominio, `BACKEND_URL`/`FRONTEND_URL` se leen recién en payments.
- **Placeholders:** ninguno; las notas de "ajustar import Boot 4" son verificaciones concretas, no pendientes de diseño.
- **Consistencia de tipos:** `AppProperties.Jwt(secret, expiresIn)`, `JwtService.generateToken(Integer,String,String)`/`parse`, `AuthenticatedUser(id,email,role)`, `ErrorResponse.of(code,message,details)` usados igual en todos los tasks.
- **Riesgo conocido:** nombres de paquetes de Boot 4 / Jackson 3 y versión de springdoc; Task 1 Step 2 y el primer `./mvnw test` los detectan temprano.
