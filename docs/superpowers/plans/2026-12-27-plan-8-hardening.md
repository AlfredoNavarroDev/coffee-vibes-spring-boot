# Hardening Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close the small security and correctness gaps found after stage 6, and make `docker compose up` work.

**Architecture:** No new modules. Small changes in `shared`, `orders` and `payments`, one MVC interceptor for rate limiting, and Docker/compose fixes. No Flyway migration.

**Tech Stack:** Java 21, Spring Boot 4.2.1, Maven, `com.bucket4j:bucket4j_jdk17-core:8.24.0` (new), Docker.

**Spec:** the design below, approved in conversation on 2026-12-27.

## Design

| Area | Change |
|---|---|
| Docker | The backend image runs as an unprivileged user |
| Docker | The frontend image builds: `output: "standalone"` in `next.config.ts` |
| Docker | `app/.env.example` documents the variables compose reads for the frontend build |
| Secrets | `MercadoPagoProperties.toString()` masks the token and the webhook secret |
| CORS | Exact match against `CORS_ORIGIN`, no prefix match |
| Numbers | A decimal in an integer field answers 400 |
| Orders | At most 20 lines per order, 20 modifiers per line, 100 units per line |
| Payments | `create-preference` answers 400 `INVALID_STATUS` "Tu pago está en revisión" while a charge is in review |
| Orders | An `ADMIN` may cancel a `PAID` order (stock returns). From `PREPARING` on it stays forbidden. The refund is made by hand in Mercado Pago |
| Orders | The expiry job cancels only `PENDING` orders, checked under the row lock |
| Auth | Rate limit per IP: `login` and `google` 10 per minute, `register` 5 per minute, 429 `TOO_MANY_REQUESTS` |

Out of scope: email verification, password recovery, automatic refunds, pagination, `Idempotency-Key`, counter payment (it does not exist: pick-up orders pay online). The sample catalog keeps loading in production, because production is a demo.

## Global Constraints

- Branch `feat/hardening`. Conventional Commits, **no** `Co-Authored-By` or attribution lines. No push, merge or tag.
- Backend version `3.0.0-beta.1.1` (`pom.xml` and `OpenApiConfig.java`). Frontend version `0.1.1`.
- `app/frontend` changes are limited to `next.config.ts`, `package.json` and `package-lock.json`. `app/legacy-backend-express` is not touched.
- Error messages in Spanish. Error envelope `{"success":false,"error":{"code","message","details?"}}`.
- No test calls Mercado Pago or Google. No secrets in the repository; never create or commit a real `.env`.
- Before writing Java, invoke the skills `spring-boot-pro` and `ponytail`. TDD: failing test first.
- Commands run in `app/backend` with `JAVA_HOME=C:\Users\Alfredo\.jdks\corretto-21.0.12`; tests need Docker.
- Paths below are relative to `app/backend/src/main/java/com/alfredontdev/coffeevibes` (main) and `app/backend/src/test/java/com/alfredontdev/coffeevibes` (test) unless they start with `app/` or `docs/`.

---

### Task 1: Input and configuration hardening

**Files:**
- Modify: `shared/config/CorsConfig.java`, `payments/gateway/MercadoPagoProperties.java`, `orders/dto/CreateOrderRequest.java`, `app/backend/src/main/resources/application.yml`
- Test: `shared/security/SecurityE2ETest.java`, `orders/OrderE2ETest.java`, `payments/gateway/MercadoPagoPropertiesTest.java` (new)

- [ ] **Step 1: Write the failing tests**

In `SecurityE2ETest`, rename `corsAllowsConfiguredOriginPrefixWithCredentials` to `corsAllowsConfiguredOriginWithCredentials` and add:

```java
@ParameterizedTest
@ValueSource(strings = {"http://localhost:3000.evil.com", "http://localhost:30001"})
void corsRejectsOriginsThatOnlyStartLikeAConfiguredOne(String origin) throws Exception {
    mvc.perform(options("/secure-probe")
            .header("Origin", origin)
            .header("Access-Control-Request-Method", "GET"))
        .andExpect(status().isForbidden());
}
```

New `payments/gateway/MercadoPagoPropertiesTest.java`:

```java
package com.alfredontdev.coffeevibes.payments.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MercadoPagoPropertiesTest {

    @Test
    void toStringHidesTheSecrets() {
        assertThat(new MercadoPagoProperties("the-token", "the-secret", true).toString())
                .doesNotContain("the-token", "the-secret")
                .contains("sandbox=true");
    }
}
```

In `OrderE2ETest`, add tests that post to `/orders` as the owner, using the helpers the file already has, and assert status 400 and that no order was stored:
- `"quantity": 1.5` answers code `BAD_REQUEST`;
- `"productId": 1.5` answers code `BAD_REQUEST`;
- 21 items answers `VALIDATION_ERROR` with message "Máximo 20 productos por pedido";
- 21 modifiers in one line answers "Máximo 20 modificadores por producto";
- `"quantity": 101` answers "Cantidad máxima 100".

Also add one asserting that 20 valid lines of quantity 1 are accepted (set the product stock to at least 20 first).

- [ ] **Step 2: Run them and see them fail**

`./mvnw -q test -Dtest='SecurityE2ETest,OrderE2ETest,MercadoPagoPropertiesTest'`

- [ ] **Step 3: Implement**

`CorsConfig`, replacing the pattern line and its comment:

```java
// Exact match: a prefix match also accepts look-alikes such as https://app.example.com.evil.io
cfg.setAllowedOrigins(props.corsOrigins());
```

`MercadoPagoProperties`:

```java
@ConfigurationProperties(prefix = "app.mp")
public record MercadoPagoProperties(String accessToken, String webhookSecret, boolean sandbox) {

    /** The generated one would print the secrets if this object ever reached a log. */
    @Override
    public String toString() {
        return "MercadoPagoProperties[accessToken=***, webhookSecret=***, sandbox=" + sandbox + "]";
    }
}
```

`application.yml`, under `spring:`:

```yaml
  jackson:
    deserialization:
      # 1.5 in an integer field is a mistake, not a 1
      accept-float-as-int: false
```

`CreateOrderRequest` (import `jakarta.validation.constraints.Max` and `Size`):

```java
@NotEmpty(message = "Debe incluir al menos un producto")
@Size(max = 20, message = "Máximo 20 productos por pedido")
List<@NotNull(message = "Producto invalido") @Valid Item> items
```

```java
@Max(value = 100, message = "Cantidad máxima 100")
Integer quantity,
@Size(max = 20, message = "Máximo 20 modificadores por producto")
List<@NotNull(message = "Modificador invalido") @Valid Modifier> modifiers
```

- [ ] **Step 4: Run the full suite** with `./mvnw clean test`. Expected: 0 failures.
- [ ] **Step 5: Commit** as `fix(shared): match CORS origins exactly and mask payment secrets` and `fix(orders): reject decimals and oversized orders`.

---

### Task 2: Cancel paid orders and hold a second checkout

**Files:**
- Modify: `orders/service/OrderService.java`, `payments/service/PendingOrderExpiry.java`, `payments/service/PaymentRecorder.java`
- Test: `orders/OrderServiceTest.java`, `orders/OrderE2ETest.java`, `payments/PendingOrderExpiryTest.java`, `payments/PaymentRecorderTest.java`

**Interfaces:**
- Produces: `public void OrderService.expire(Integer id)`, which cancels only a `PENDING` order and throws `BadRequestException` otherwise.

- [ ] **Step 1: Write the failing tests**

`OrderServiceTest`: add `"PAID,CANCELLED"` to the allowed transitions; remove it from the rejected ones; change the message of `"DELIVERED,CANCELLED"` to "Solo se puede cancelar un pedido pendiente o pagado" and add `PREPARING,CANCELLED` and `READY,CANCELLED` with the same message. Add:

```java
@Test
void expireNeverCancelsAPaidOrder() {
    // same order setup as the other updateStatus tests, with status PAID
    assertThatThrownBy(() -> service.expire(1)).isInstanceOf(BadRequestException.class);
    assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
    verifyNoInteractions(products);
}
```

`OrderE2ETest`: an `ADMIN` cancels a `PAID` order; status is `CANCELLED` and the stock is back.

`PendingOrderExpiryTest`: replace every `updateStatus(n, OrderStatus.CANCELLED)` with `expire(n)`. `expire` is `void`, so the stubbed failure becomes `doThrow(new BadRequestException("paid")).when(orderService).expire(2);`.

`PaymentRecorderTest`:

```java
@Test
void noSecondCheckoutWhileAChargeIsInReview() {
    Payment inReview = new Payment(1, new BigDecimal("17.00"));
    inReview.setMpPaymentId("55");
    attempts.add(inReview);

    assertThatThrownBy(() -> recorder.draft(1, 7)).hasMessage("Tu pago está en revisión");
    assertThatThrownBy(() -> recorder.savePreference(1, "pref")).hasMessage("Tu pago está en revisión");
    verify(payments, never()).save(any());
}
```

The existing tests already cover that a preference row without `mpPaymentId`, and a rejected charge, allow a new checkout; check that they do, and add the rejected case if it is missing.

- [ ] **Step 2: Run them and see them fail**

`./mvnw -q test -Dtest='OrderServiceTest,OrderE2ETest,PendingOrderExpiryTest,PaymentRecorderTest'`

- [ ] **Step 3: Implement**

`OrderService`:

```java
@Transactional
public OrderResponse updateStatus(Integer id, OrderStatus next) {
    Order order = orders.findForUpdateById(id).orElseThrow(OrderService::notFound);
    checkTransition(order.getStatus(), next);
    apply(order, next);
    orders.flush(); // fire @PreUpdate so the response carries the fresh updatedAt
    return mapper.flat(order);
}

/** For the expiry job: an order paid meanwhile must not be cancelled, although an administrator may do it. */
@Transactional
public void expire(Integer id) {
    Order order = orders.findForUpdateById(id).orElseThrow(OrderService::notFound);
    if (order.getStatus() != OrderStatus.PENDING) {
        throw new BadRequestException("El pedido ya no está pendiente");
    }
    apply(order, OrderStatus.CANCELLED);
}

private void apply(Order order, OrderStatus next) {
    order.setStatus(next);
    if (next == OrderStatus.CANCELLED) {
        returnStock(order);
    }
}
```

In `checkTransition`:

```java
} else if (next == OrderStatus.CANCELLED) {
    if (current != OrderStatus.PENDING && current != OrderStatus.PAID) {
        error = "Solo se puede cancelar un pedido pendiente o pagado";
    }
}
```

`PendingOrderExpiry.run`: call `orderService.expire(id)` instead of `orderService.updateStatus(id, OrderStatus.CANCELLED)`.

`PaymentRecorder`: call `requireNoChargeInReview(orderId)` right after `requirePending(order)` in both `draft` and `savePreference`:

```java
/** A second checkout while the first charge is still undecided can end up charging twice. */
private void requireNoChargeInReview(Integer orderId) {
    boolean inReview = payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId).stream()
            .anyMatch(p -> p.getStatus() == PaymentStatus.PENDING && p.getMpPaymentId() != null);
    if (inReview) {
        throw invalidStatus("Tu pago está en revisión");
    }
}
```

- [ ] **Step 4: Run the full suite** with `./mvnw clean test`. Expected: 0 failures.
- [ ] **Step 5: Commit** as `feat(orders): let an admin cancel a paid order` and `feat(payments): hold a second checkout while a charge is in review`.

---

### Task 3: Rate limit on authentication

**Files:**
- Create: `shared/security/RateLimitProperties.java`, `shared/security/AuthRateLimiter.java`, `shared/config/WebConfig.java`
- Modify: `app/backend/pom.xml`, `app/backend/src/main/resources/application.yml`, `app/backend/src/test/resources/config/application.yml`
- Test: `shared/security/AuthRateLimitE2ETest.java` (new)

**Interfaces:**
- Produces: properties `app.rate-limit.login`, `app.rate-limit.google`, `app.rate-limit.register` (requests per minute and IP).

- [ ] **Step 1: Write the failing test**

`AuthRateLimitE2ETest`, `@SpringBootTest(properties = {"app.rate-limit.login=2", "app.rate-limit.register=1", "app.rate-limit.google=1"})`, with `@AutoConfigureMockMvc`, `@ActiveProfiles("dev")`, `@Import(PostgresTestContainerConfig.class)`. Use a different client address per test (`.with(r -> { r.setRemoteAddr("10.0.0.1"); return r; })`) so tests do not share buckets:
- two logins with a wrong password answer 401 and the third answers 429, `$.error.code` = `TOO_MANY_REQUESTS`, `$.error.message` = "Demasiados intentos, espera un momento";
- after that, another address still gets 401;
- the second `register` from one address answers 429, and `login` from that same address still works (separate buckets);
- the second `google` call answers 429 (an empty body `{}` is enough: the first answers 400);
- `GET /products` is never limited (10 calls, all 200);
- a 429 answered to `Origin: http://localhost:3000` still carries `Access-Control-Allow-Origin`.

- [ ] **Step 2: Run it and see it fail**: `./mvnw -q test -Dtest=AuthRateLimitE2ETest`

- [ ] **Step 3: Implement**

`pom.xml`:

```xml
<dependency>
    <groupId>com.bucket4j</groupId>
    <artifactId>bucket4j_jdk17-core</artifactId>
    <version>8.24.0</version>
</dependency>
```

`RateLimitProperties`:

```java
package com.alfredontdev.coffeevibes.shared.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Requests per minute and client address. */
@ConfigurationProperties(prefix = "app.rate-limit")
public record RateLimitProperties(int login, int google, int register) {}
```

`AuthRateLimiter`:

```java
package com.alfredontdev.coffeevibes.shared.security;

import com.alfredontdev.coffeevibes.shared.error.AppException;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Slows password guessing and account spam. The client is the connection's address: behind a proxy,
 * server.forward-headers-strategy must be configured or everyone shares one bucket.
 */
@Component
public class AuthRateLimiter implements HandlerInterceptor {

    private static final int MAX_BUCKETS = 10_000;

    private final RateLimitProperties limits;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public AuthRateLimiter(RateLimitProperties limits) {
        this.limits = limits;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!"POST".equals(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        int perMinute = switch (path) {
            case "/auth/login" -> limits.login();
            case "/auth/google" -> limits.google();
            default -> limits.register();
        };
        // shortcut: in memory and reset when full; use a shared store if there is more than one instance
        if (buckets.size() >= MAX_BUCKETS) {
            buckets.clear();
        }
        Bucket bucket = buckets.computeIfAbsent(path + " " + request.getRemoteAddr(), key -> Bucket.builder()
                .addLimit(limit -> limit.capacity(perMinute).refillGreedy(perMinute, Duration.ofMinutes(1)))
                .build());
        if (!bucket.tryConsume(1)) {
            throw new AppException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS",
                    "Demasiados intentos, espera un momento");
        }
        return true;
    }
}
```

`WebConfig`:

```java
package com.alfredontdev.coffeevibes.shared.config;

import com.alfredontdev.coffeevibes.shared.security.AuthRateLimiter;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AuthRateLimiter rateLimiter;

    public WebConfig(AuthRateLimiter rateLimiter) {
        this.rateLimiter = rateLimiter;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rateLimiter).addPathPatterns("/auth/login", "/auth/google", "/auth/register");
    }
}
```

`application.yml`, under `app:`:

```yaml
  rate-limit:
    login: 10
    google: 10
    register: 5
```

Test `config/application.yml`, under `app:` (the other tests log in many times from one address):

```yaml
  rate-limit:
    login: 1000
    google: 1000
    register: 1000
```

If a `@WebMvcTest` or other slice stops loading because of `WebConfig`, fix the slice, not the limit.

- [ ] **Step 4: Run the full suite** with `./mvnw clean test`. Expected: 0 failures.
- [ ] **Step 5: Commit** as `feat(auth): limit login, google and register per address`.

---

### Task 4: Docker images and compose

**Files:**
- Modify: `app/backend/Dockerfile`, `app/frontend/next.config.ts`, `app/frontend/package.json`, `app/frontend/package-lock.json`
- Create: `app/.env.example`

- [ ] **Step 1: See the failure**: `docker build -t cv-frontend-check app/frontend` fails on `/app/.next/standalone: not found`.

- [ ] **Step 2: Fix the frontend.** In `next.config.ts` add `output: "standalone",` as the first property. Set the version to `0.1.1` in `package.json` and in the two places of `package-lock.json` that hold the project version.

- [ ] **Step 3: Run the backend unprivileged.** In the runner stage of `app/backend/Dockerfile`, before `COPY`:

```dockerfile
RUN addgroup -S app && adduser -S -G app app
```

and before `ENTRYPOINT`:

```dockerfile
USER app
```

- [ ] **Step 4: Create `app/.env.example`**

```bash
# Variables que docker compose usa al construir el frontend. Copiar a app/.env.
# Las del backend van aparte, en app/backend/.env.
NEXT_PUBLIC_API_URL=http://localhost:3000/api
NEXT_PUBLIC_GOOGLE_CLIENT_ID=
```

- [ ] **Step 5: Verify by running the containers** (do not create any `.env` file):

```bash
docker build -t cv-backend-check app/backend
docker build -t cv-frontend-check app/frontend
docker network create cv-check
docker run -d --name cv-check-db --network cv-check -e POSTGRES_PASSWORD=check -e POSTGRES_DB=coffee postgres:17-alpine
docker run -d --name cv-check-api --network cv-check -p 3900:3000 -e DB_URL=jdbc:postgresql://cv-check-db:5432/coffee -e DB_USER=postgres -e DB_PASSWORD=check -e JWT_SECRET=only-for-this-check-0123456789012345 cv-backend-check
docker run -d --name cv-check-web -p 3901:3001 cv-frontend-check
curl --retry 30 --retry-delay 2 --retry-all-errors http://localhost:3900/api/health
curl --retry 15 --retry-delay 2 --retry-all-errors -o /dev/null -w "%{http_code}\n" http://localhost:3901/
docker exec cv-check-api id
```

Expected: the health JSON, `200`, and a user other than root. Then remove only what this step created: the three containers, the network and the two `cv-*-check` images.

- [ ] **Step 6: Commit** as `fix(docker): run the backend unprivileged and build the frontend image`.

---

### Task 5: Version and documentation

**Files:**
- Modify: `app/backend/pom.xml`, `shared/config/OpenApiConfig.java`, `README.md`, `docs/pendientes.md`, `docs/cambios-frontend.md`, `docs/superpowers/specs/2026-12-26-orders-module-design.md`, `docs/superpowers/specs/2026-12-26-payments-module-design.md`

- [ ] **Step 1:** Set `3.0.0-beta.1.1` in `pom.xml` (project version only) and `OpenApiConfig.java`. Run `./mvnw clean test`. Commit as `chore: bump backend to 3.0.0-beta.1.1`.
- [ ] **Step 2: README** (Spanish): exact CORS match; `app/.env` and `app/backend/.env` for compose; `APP_MP_SANDBOX=true` to test payments in the sandbox, because the image runs the `prod` profile; rate limits; order limits; cancellation of paid orders.
- [ ] **Step 3: pendientes:** check every open item against the code. Move to "Resueltos", with the commit, those closed by this branch: second checkout, `toString` secrets, CORS prefix, root image, decimals, line limit. Keep the rate limit part of the `/auth/*` item as resolved and leave the rest open. Add: the rate limit is in memory and uses the connection address (configure forwarded headers behind a proxy); a paid order can be cancelled but the refund is manual; Swagger UI is public in `prod`. Record the decisions: counter payment does not exist; refunds and chargebacks are not automated; email verification and password recovery are out of scope; the sample catalog stays because production is a demo. Update "Última revisión".
- [ ] **Step 4: cambios-frontend:** the admin needs "Cancelar pedido" for `PAID` too, with a warning to refund in Mercado Pago (adjust item 5); show the 429 and "Tu pago está en revisión" messages.
- [ ] **Step 5: Specs:** in the orders design, `PAID` can be cancelled by an `ADMIN` and the new limits; in the payments design, the new error row and the expiry job cancelling only `PENDING`.
- [ ] **Step 6: Commit** as `docs: document the hardening changes`.
