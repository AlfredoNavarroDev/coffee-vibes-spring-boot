# Payments Module Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Steps use checkbox (`- [ ]`) syntax. Before writing Java, invoke the skills `spring-boot-pro` and `ponytail`.

**Goal:** The four `/api/payments` endpoints with Mercado Pago, exactly-once charge processing and expiry of unpaid orders.

**Architecture:** New package `payments/`. A `PaymentGateway` interface isolates the Mercado Pago SDK. Every charge, whether it comes from the webhook, from verify or from the expiry job, goes through `PaymentRecorder.apply`, which locks the order row and only lets the payment status move forward. Calls to Mercado Pago happen outside database transactions.

**Tech Stack:** Java 21, Spring Boot 4.2.1, Spring Data JPA, PostgreSQL (Flyway V1 already has `Payment`; no new migration), `com.mercadopago:sdk-java` 3.7.0, JUnit 5, Mockito, MockMvc, Testcontainers.

**Spec:** `docs/superpowers/specs/2026-12-26-payments-module-design.md` (read it first).

## Global Constraints

- Branch `feat/payments`. Conventional Commits, **no `Co-Authored-By` or any attribution line**. No push, merge or tag.
- Base package `com.alfredontdev.coffeevibes`. Java paths below are relative to `app/backend/src/{main,test}/java/com/alfredontdev/coffeevibes/`.
- Run from `app/backend` with `JAVA_HOME=C:\Users\Alfredo\.jdks\corretto-21.0.12`; Docker must be running. Command: `./mvnw -q test -Dtest=ClassName`.
- Spanish API messages are copied literally from this plan.
- Money is `BigDecimal`, `precision = 10, scale = 2`, serialized as a string with two decimals. Currency `PEN`.
- Only new dependency: `com.mercadopago:sdk-java:3.7.0`.
- No test may call Mercado Pago.
- Never log `MP_ACCESS_TOKEN`, `MP_WEBHOOK_SECRET` or the `x-signature` header.
- TDD: run each new test and see it fail before implementing.
- Do not modify `app/frontend` or `app/legacy-backend-express`.
- Entities use quoted identifiers and the standard physical naming strategy: field names equal column names.
- E2E and concurrency tests are not `@Transactional` and delete only the rows they create. Delete `"Payment"` rows before `"Order"` rows.

---

### Task 1: Payment entity and `payment` in order responses

**Files:**
- Create: `payments/entity/{PaymentStatus,Payment}.java`, `payments/repository/PaymentRepository.java`, `payments/dto/PaymentResponse.java`
- Modify: `orders/dto/OrderResponse.java`, `orders/service/{OrderMapper,OrderService}.java`
- Test: `payments/PaymentRepositoryTest.java`, `payments/PaymentResponseTest.java`; modify `orders/OrderServiceTest.java`, `orders/OrderE2ETest.java`

**Interfaces (Produces):**
- `PaymentStatus { PENDING, REJECTED, APPROVED, REFUNDED }`, `static PaymentStatus fromGateway(String)`
- `Payment(Integer orderId, BigDecimal amount)` with getters/setters for `mpPaymentId`, `mpPreferenceId`, `status`, `amount`
- `PaymentRepository`: `findByMpPaymentId(String)`, `existsByOrderId(Integer)`, `findByOrderIdOrderByCreatedAtAscIdAsc(Integer)`, `findByOrderIdInOrderByCreatedAtAscIdAsc(Collection<Integer>)`
- `PaymentResponse.current(List<Payment>)` returns `Optional<PaymentResponse>`
- `OrderMapper.detailed(Order, User, Optional<PaymentResponse>)`

- [ ] **Step 1: Write the failing tests**

`payments/PaymentResponseTest.java`:

```java
package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.payments.dto.PaymentResponse;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PaymentResponseTest {

    private static Payment payment(String mpId, PaymentStatus status) {
        Payment p = new Payment(1, new BigDecimal("10"));
        p.setMpPaymentId(mpId);
        p.setStatus(status);
        return p;
    }

    @Test
    void theFirstApprovedWins() {
        var found = PaymentResponse.current(List.of(payment("1", PaymentStatus.REJECTED),
                payment("2", PaymentStatus.APPROVED), payment("3", PaymentStatus.APPROVED)));

        assertThat(found).get().extracting(PaymentResponse::mpPaymentId).isEqualTo("2");
    }

    @Test
    void withoutAnApprovedOneTheMostRecentWins() {
        var found = PaymentResponse.current(List.of(payment("1", PaymentStatus.REJECTED),
                payment("2", PaymentStatus.PENDING)));

        assertThat(found).get().extracting(PaymentResponse::mpPaymentId).isEqualTo("2");
        assertThat(found.orElseThrow().amount()).hasToString("10.00");
        assertThat(PaymentResponse.current(List.of())).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"approved,APPROVED", "rejected,REJECTED", "cancelled,REJECTED", "refunded,REFUNDED",
            "charged_back,REFUNDED", "in_process,PENDING", "in_mediation,PENDING", "pending,PENDING"})
    void mapsMercadoPagoStatuses(String raw, PaymentStatus expected) {
        assertThat(PaymentStatus.fromGateway(raw)).isEqualTo(expected);
    }
}
```

`payments/PaymentRepositoryTest.java`:

```java
package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.orders.entity.DeliveryType;
import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class PaymentRepositoryTest {

    @Autowired PaymentRepository payments;
    @Autowired OrderRepository orders;
    @Autowired UserRepository users;
    @Autowired EntityManager em;

    private Integer newOrder(String email) {
        Order order = new Order();
        order.setUserId(users.saveAndFlush(new User(email, "U", "h")).getId());
        order.setDeliveryType(DeliveryType.LOCAL);
        order.setSubtotal(new BigDecimal("11.00"));
        order.setDeliveryFee(BigDecimal.ZERO);
        order.setTotal(new BigDecimal("11.00"));
        return orders.saveAndFlush(order).getId();
    }

    @Test
    void storesSeveralAttemptsAndReadsThemBackInOrder() {
        Integer orderId = newOrder("pay-repo@x.com");
        Payment open = new Payment(orderId, new BigDecimal("11.00"));
        open.setMpPreferenceId("pref-1");
        payments.saveAndFlush(open);
        Payment charge = new Payment(orderId, new BigDecimal("11.00"));
        charge.setMpPaymentId("123");
        charge.setStatus(PaymentStatus.APPROVED);
        payments.saveAndFlush(charge);
        em.clear();

        assertThat(payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId))
                .extracting(Payment::getStatus).containsExactly(PaymentStatus.PENDING, PaymentStatus.APPROVED);
        assertThat(payments.findByOrderIdInOrderByCreatedAtAscIdAsc(List.of(orderId))).hasSize(2);
        assertThat(payments.findByMpPaymentId("123")).isPresent();
        assertThat(payments.existsByOrderId(orderId)).isTrue();
        assertThat(payments.existsByOrderId(orderId + 1000)).isFalse();
    }
}
```

In `orders/OrderE2ETest.java` add the test below, and add `jdbc.update("delete from \"Payment\" where \"orderId\" in (" + mine + ")", ids);` before the `"Order"` delete in `cleanUp`:

```java
    @Test
    void ordersCarryTheirPayment() throws Exception {
        int id = create(local(muffinLine(1)));
        jdbc.update("insert into \"Payment\" (\"orderId\", \"mpPaymentId\", \"status\", \"amount\") "
                + "values (?, 'mp-ord-1', 'APPROVED', 4.50)", id);

        mvc.perform(as(owner, get("/orders/" + id)))
                .andExpect(jsonPath("$.data.payment.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.payment.amount").value("4.50"))
                .andExpect(jsonPath("$.data.payment.mpPaymentId").value("mp-ord-1"));
        mvc.perform(as(owner, get("/orders")))
                .andExpect(jsonPath("$.data[0].payment.status").value("APPROVED"));
    }
```

In `orders/OrderServiceTest.java` add `@Mock PaymentRepository payments;` and pass it as the last constructor argument of `OrderService`. Where a test stubs or verifies `mapper.detailed`, add a third matcher `any()`.

- [ ] **Step 2: Run and see them fail**

`./mvnw -q test -Dtest="Payment*Test,OrderServiceTest,OrderE2ETest"` — compilation errors: package `payments` does not exist.

- [ ] **Step 3: Implement**

`payments/entity/PaymentStatus.java`:

```java
package com.alfredontdev.coffeevibes.payments.entity;

/** Declaration order is the rank: a payment only moves forward, so late or repeated notices do nothing. */
public enum PaymentStatus {
    PENDING, REJECTED, APPROVED, REFUNDED;

    public static PaymentStatus fromGateway(String status) {
        return switch (status) {
            case "approved" -> APPROVED;
            case "rejected", "cancelled" -> REJECTED;
            case "refunded", "charged_back" -> REFUNDED;
            default -> PENDING;
        };
    }
}
```

`payments/entity/Payment.java`:

```java
package com.alfredontdev.coffeevibes.payments.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One row per attempt. A row without "mpPaymentId" is a preference still waiting for its charge. */
@Entity
@Getter
@Setter
@NoArgsConstructor
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, updatable = false)
    private Integer orderId;

    private String mpPaymentId;
    private String mpPreferenceId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private PaymentStatus status = PaymentStatus.PENDING;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    public Payment(Integer orderId, BigDecimal amount) {
        this.orderId = orderId;
        this.amount = amount;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
```

`payments/repository/PaymentRepository.java`:

```java
package com.alfredontdev.coffeevibes.payments.repository;

import com.alfredontdev.coffeevibes.payments.entity.Payment;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, Integer> {

    Optional<Payment> findByMpPaymentId(String mpPaymentId);

    boolean existsByOrderId(Integer orderId);

    List<Payment> findByOrderIdOrderByCreatedAtAscIdAsc(Integer orderId);

    List<Payment> findByOrderIdInOrderByCreatedAtAscIdAsc(Collection<Integer> orderIds);
}
```

`payments/dto/PaymentResponse.java`:

```java
package com.alfredontdev.coffeevibes.payments.dto;

import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public record PaymentResponse(
        Integer id,
        Integer orderId,
        String mpPaymentId,
        String mpPreferenceId,
        PaymentStatus status,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
        Instant createdAt,
        Instant updatedAt) {

    public static PaymentResponse from(Payment p) {
        return new PaymentResponse(p.getId(), p.getOrderId(), p.getMpPaymentId(), p.getMpPreferenceId(),
                p.getStatus(), p.getAmount().setScale(2, RoundingMode.HALF_UP), p.getCreatedAt(), p.getUpdatedAt());
    }

    /** The one payment the API shows: the first approved attempt, else the newest. Oldest first in. */
    public static Optional<PaymentResponse> current(List<Payment> attempts) {
        return attempts.stream()
                .filter(p -> p.getStatus() == PaymentStatus.APPROVED)
                .findFirst()
                .or(() -> attempts.isEmpty() ? Optional.empty() : Optional.of(attempts.getLast()))
                .map(PaymentResponse::from);
    }
}
```

`orders/dto/OrderResponse.java`: change the last component to `@JsonInclude(JsonInclude.Include.NON_NULL) Optional<PaymentResponse> payment` (import `com.alfredontdev.coffeevibes.payments.dto.PaymentResponse`) and update the class Javadoc to `JSON null (for "address" on LOCAL orders and "payment" before any attempt)`.

`orders/service/OrderMapper.java`: `detailed` takes a third argument and passes it to `build`, whose last parameter becomes `Optional<PaymentResponse>`:

```java
    public OrderResponse detailed(Order o, User user, Optional<PaymentResponse> payment) {
        AddressResponse address = o.getDeliveryType() == DeliveryType.DELIVERY
                ? new AddressResponse(o.getAddressId(), o.getUserId(), o.getDeliveryStreet(),
                        o.getDeliveryCity(), o.getDeliveryReference(), false)
                : null;
        return build(o, new OrderResponse.UserSummary(user.getId(), user.getName(), user.getEmail()),
                Optional.ofNullable(address), items(o), payment);
    }
```

`orders/service/OrderService.java`: inject `PaymentRepository payments` (field and last constructor argument). In `list`, after loading `owners`:

```java
        Map<Integer, List<Payment>> attempts = payments
                .findByOrderIdInOrderByCreatedAtAscIdAsc(found.stream().map(Order::getId).toList())
                .stream().collect(Collectors.groupingBy(Payment::getOrderId));
        return found.stream()
                .map(o -> mapper.detailed(o, owners.get(o.getUserId()),
                        PaymentResponse.current(attempts.getOrDefault(o.getId(), List.of()))))
                .toList();
```

In `get`:

```java
        return mapper.detailed(order, users.findById(order.getUserId()).orElseThrow(),
                PaymentResponse.current(payments.findByOrderIdOrderByCreatedAtAscIdAsc(id)));
```

- [ ] **Step 4: Run and see them pass** — same command.
- [ ] **Step 5: Commit** — `git commit -m "feat(payments): add payment attempts and show them in orders"`

---

### Task 2: Gateway interface and exactly-once charge processing

**Files:**
- Create: `payments/gateway/{PaymentGateway,PaymentGatewayException,GatewayPayment,PreferenceDraft,CreatedPreference}.java`, `payments/service/{PaymentRecorder,PaymentProperties}.java`
- Modify: `app/backend/src/main/resources/application.yml`
- Test: `payments/PaymentRecorderTest.java`

**Interfaces:**
- Consumes: Task 1.
- Produces:
  - `PaymentGateway`: `CreatedPreference createPreference(PreferenceDraft)`, `Optional<GatewayPayment> findPayment(long)`, `List<GatewayPayment> searchPayments(Integer orderId)` (newest first)
  - `GatewayPayment(String id, Integer orderId, String status, BigDecimal amount, String currency)` with `PaymentStatus paymentStatus()`
  - `PreferenceDraft(Integer orderId, List<PreferenceDraft.Line> lines, Instant expiresAt, String returnUrl)`, `Line(String title, int quantity, BigDecimal unitPrice)`
  - `CreatedPreference(String id, String initPoint, String sandboxInitPoint)`
  - `PaymentProperties(Duration orderTtl, String frontendUrl)`
  - `PaymentRecorder`: `PreferenceDraft draft(Integer orderId, Integer userId)`, `void savePreference(Integer orderId, String preferenceId)`, `void apply(GatewayPayment)`

- [ ] **Step 1: Write the failing test**

`payments/PaymentRecorderTest.java`:

```java
package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.catalog.entity.Size;
import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.entity.OrderItem;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PreferenceDraft;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.payments.service.PaymentProperties;
import com.alfredontdev.coffeevibes.payments.service.PaymentRecorder;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.alfredontdev.coffeevibes.shared.error.ForbiddenException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentRecorderTest {

    @Mock OrderRepository orders;
    @Mock PaymentRepository payments;

    private PaymentRecorder recorder;
    private Order order;
    private final List<Payment> attempts = new ArrayList<>();

    @BeforeEach
    void setUp() {
        recorder = new PaymentRecorder(orders, payments,
                new PaymentProperties(Duration.ofMinutes(60), "http://front"));
        order = new Order();
        order.setId(1);
        order.setUserId(7);
        order.setDeliveryFee(new BigDecimal("5.00"));
        order.setTotal(new BigDecimal("17.00"));
        order.setCreatedAt(Instant.now());
        OrderItem item = new OrderItem();
        item.setProductName("Latte");
        item.setSize(Size.LARGE);
        item.setQuantity(2);
        item.setTotalPrice(new BigDecimal("12.00"));
        order.addItem(item);
        lenient().when(orders.findForUpdateById(1)).thenReturn(Optional.of(order));
        lenient().when(orders.findById(1)).thenReturn(Optional.of(order));
        lenient().when(payments.findByOrderIdOrderByCreatedAtAscIdAsc(1)).thenReturn(attempts);
    }

    private static GatewayPayment charge(String status, String amount) {
        return new GatewayPayment("99", 1, status, new BigDecimal(amount), "PEN");
    }

    private Payment stored(String mpId, PaymentStatus status) {
        Payment p = new Payment(1, new BigDecimal("17.00"));
        p.setMpPaymentId(mpId);
        p.setStatus(status);
        attempts.add(p);
        lenient().when(payments.findByMpPaymentId(mpId)).thenReturn(Optional.ofNullable(mpId == null ? null : p));
        return p;
    }

    private Payment saved() {
        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(payments).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void anApprovedChargeFillsTheOpenRowAndPaysTheOrder() {
        Payment open = stored(null, PaymentStatus.PENDING);

        recorder.apply(charge("approved", "17.00"));

        assertThat(saved()).isSameAs(open);
        assertThat(open.getMpPaymentId()).isEqualTo("99");
        assertThat(open.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void aRepeatedNoticeChangesNothing() {
        stored("99", PaymentStatus.APPROVED);
        order.setStatus(OrderStatus.PREPARING);

        recorder.apply(charge("approved", "17.00"));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PREPARING);
    }

    @Test
    void aStaleNoticeDoesNotMoveThePaymentBack() {
        Payment p = stored("99", PaymentStatus.APPROVED);

        recorder.apply(charge("in_process", "17.00"));

        assertThat(p.getStatus()).isEqualTo(PaymentStatus.APPROVED);
    }

    @Test
    void aRejectionLeavesTheOrderPending() {
        recorder.apply(charge("rejected", "17.00"));

        assertThat(saved().getStatus()).isEqualTo(PaymentStatus.REJECTED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CANCELLED", "PAID", "DELIVERED"})
    void aChargeForAnOrderThatIsNotPendingIsOnlyRecorded(OrderStatus status) {
        order.setStatus(status);

        recorder.apply(charge("approved", "17.00"));

        assertThat(saved().getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(order.getStatus()).isEqualTo(status);
    }

    @ParameterizedTest
    @CsvSource({"16.99,PEN", "17.00,USD"})
    void aWrongAmountOrCurrencyDoesNotPayTheOrder(String amount, String currency) {
        recorder.apply(new GatewayPayment("99", 1, "approved", new BigDecimal(amount), currency));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void chargesWithoutAKnownOrderAreIgnored() {
        recorder.apply(new GatewayPayment("99", null, "approved", BigDecimal.TEN, "PEN"));
        recorder.apply(new GatewayPayment("99", 404, "approved", BigDecimal.TEN, "PEN"));

        verify(payments, never()).save(any());
    }

    @Test
    void draftsOneLinePerItemPlusTheDeliveryFee() {
        PreferenceDraft draft = recorder.draft(1, 7);

        assertThat(draft.lines()).containsExactly(
                new PreferenceDraft.Line("Latte - LARGE", 2, new BigDecimal("6.00")),
                new PreferenceDraft.Line("Costo de envio", 1, new BigDecimal("5.00")));
        assertThat(draft.returnUrl()).isEqualTo("http://front/pedidos/1");
        assertThat(draft.expiresAt()).isEqualTo(order.getCreatedAt().plus(Duration.ofMinutes(60)));
    }

    @Test
    void draftRejectsStrangersPaidAndExpiredOrders() {
        assertThatThrownBy(() -> recorder.draft(1, 8)).isInstanceOf(ForbiddenException.class)
                .hasMessage("No tienes permiso para pagar este pedido");

        order.setCreatedAt(Instant.now().minus(Duration.ofMinutes(61)));
        assertThatThrownBy(() -> recorder.draft(1, 7)).isInstanceOf(AppException.class)
                .hasMessage("El pedido venció, vuelve a crearlo");

        order.setStatus(OrderStatus.PAID);
        assertThatThrownBy(() -> recorder.draft(1, 7)).isInstanceOf(AppException.class)
                .hasMessage("El pedido no esta pendiente de pago");
    }

    @Test
    void savingAPreferenceReusesTheOpenRow() {
        Payment open = stored(null, PaymentStatus.PENDING);

        recorder.savePreference(1, "pref-2");

        assertThat(saved()).isSameAs(open);
        assertThat(open.getMpPreferenceId()).isEqualTo("pref-2");
    }

    @Test
    void savingAPreferenceAfterAChargeAddsARow() {
        stored("99", PaymentStatus.REJECTED);

        recorder.savePreference(1, "pref-2");

        assertThat(saved().getMpPaymentId()).isNull();
    }
}
```

- [ ] **Step 2: Run and see it fail** — `./mvnw -q test -Dtest=PaymentRecorderTest`
- [ ] **Step 3: Implement**

`payments/gateway/PaymentGateway.java`:

```java
package com.alfredontdev.coffeevibes.payments.gateway;

import java.util.List;
import java.util.Optional;

/** Every method throws {@link PaymentGatewayException} when the provider cannot be reached or refuses. */
public interface PaymentGateway {

    CreatedPreference createPreference(PreferenceDraft draft);

    Optional<GatewayPayment> findPayment(long paymentId);

    /** Newest first. */
    List<GatewayPayment> searchPayments(Integer orderId);
}
```

`payments/gateway/PaymentGatewayException.java`:

```java
package com.alfredontdev.coffeevibes.payments.gateway;

public class PaymentGatewayException extends RuntimeException {
    public PaymentGatewayException(String message) {
        super(message);
    }

    public PaymentGatewayException(String message, Throwable cause) {
        super(message, cause);
    }
}
```

`payments/gateway/GatewayPayment.java`:

```java
package com.alfredontdev.coffeevibes.payments.gateway;

import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import java.math.BigDecimal;

/** A charge as the provider reports it. {@code orderId} is null when its reference is not one of ours. */
public record GatewayPayment(String id, Integer orderId, String status, BigDecimal amount, String currency) {

    public PaymentStatus paymentStatus() {
        return PaymentStatus.fromGateway(status);
    }
}
```

`payments/gateway/PreferenceDraft.java`:

```java
package com.alfredontdev.coffeevibes.payments.gateway;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record PreferenceDraft(Integer orderId, List<Line> lines, Instant expiresAt, String returnUrl) {

    public record Line(String title, int quantity, BigDecimal unitPrice) {}
}
```

`payments/gateway/CreatedPreference.java`:

```java
package com.alfredontdev.coffeevibes.payments.gateway;

public record CreatedPreference(String id, String initPoint, String sandboxInitPoint) {}
```

`payments/service/PaymentProperties.java`:

```java
package com.alfredontdev.coffeevibes.payments.service;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.payments")
public record PaymentProperties(Duration orderTtl, String frontendUrl) {}
```

`application.yml`, under `app:`:

```yaml
  payments:
    order-ttl: ${ORDER_PAYMENT_TTL:60m}
    frontend-url: ${FRONTEND_URL:http://localhost:3001}
```

`payments/service/PaymentRecorder.java`:

```java
package com.alfredontdev.coffeevibes.payments.service;

import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.entity.OrderItem;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PreferenceDraft;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.alfredontdev.coffeevibes.shared.error.ForbiddenException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every database step of a payment. Writes lock the order row first, which serializes the webhook, verify,
 * the expiry job and the administrator. Nothing here calls the provider.
 */
@Service
public class PaymentRecorder {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecorder.class);
    private static final String CURRENCY = "PEN";

    private final OrderRepository orders;
    private final PaymentRepository payments;
    private final PaymentProperties properties;

    public PaymentRecorder(OrderRepository orders, PaymentRepository payments, PaymentProperties properties) {
        this.orders = orders;
        this.payments = payments;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public PreferenceDraft draft(Integer orderId, Integer userId) {
        Order order = orders.findById(orderId).orElseThrow(() -> new NotFoundException("Pedido no encontrado"));
        if (!order.getUserId().equals(userId)) {
            throw new ForbiddenException("No tienes permiso para pagar este pedido");
        }
        requirePending(order);
        Instant expiresAt = order.getCreatedAt().plus(properties.orderTtl());
        if (!expiresAt.isAfter(Instant.now())) {
            throw invalidStatus("El pedido venció, vuelve a crearlo");
        }
        List<PreferenceDraft.Line> lines = new ArrayList<>();
        for (OrderItem item : order.getItems()) {
            String title = item.getSize() == null ? item.getProductName()
                    : item.getProductName() + " - " + item.getSize();
            // exact: totalPrice was computed as unit price times quantity
            lines.add(new PreferenceDraft.Line(title, item.getQuantity(), item.getTotalPrice()
                    .divide(BigDecimal.valueOf(item.getQuantity()), 2, RoundingMode.HALF_UP)));
        }
        if (order.getDeliveryFee().signum() > 0) {
            lines.add(new PreferenceDraft.Line("Costo de envio", 1, order.getDeliveryFee()));
        }
        return new PreferenceDraft(orderId, lines, expiresAt, properties.frontendUrl() + "/pedidos/" + orderId);
    }

    @Transactional
    public void savePreference(Integer orderId, String preferenceId) {
        Order order = orders.findForUpdateById(orderId)
                .orElseThrow(() -> new NotFoundException("Pedido no encontrado"));
        requirePending(order); // it may have been cancelled while the provider was answering
        Payment row = openRow(orderId).orElseGet(() -> new Payment(orderId, order.getTotal()));
        row.setMpPreferenceId(preferenceId);
        row.setAmount(order.getTotal());
        payments.save(row);
    }

    /** Idempotent: applying the same charge again changes nothing. */
    @Transactional
    public void apply(GatewayPayment charge) {
        Optional<Order> found = charge.orderId() == null ? Optional.empty()
                : orders.findForUpdateById(charge.orderId());
        if (found.isEmpty()) {
            log.warn("Payment {} does not belong to any order", charge.id());
            return;
        }
        Order order = found.get();
        Payment row = payments.findByMpPaymentId(charge.id())
                .or(() -> openRow(order.getId()))
                .orElseGet(() -> new Payment(order.getId(), order.getTotal()));
        if (!row.getOrderId().equals(order.getId())) {
            log.error("Payment {} is already stored for order {}, not {}", charge.id(), row.getOrderId(),
                    order.getId());
            return;
        }
        PaymentStatus next = charge.paymentStatus();
        boolean advances = next.compareTo(row.getStatus()) > 0;
        row.setMpPaymentId(charge.id());
        if (advances) {
            row.setStatus(next);
            if (charge.amount() != null && charge.amount().signum() >= 0) {
                row.setAmount(charge.amount());
            }
        }
        payments.save(row);
        if (advances && next == PaymentStatus.APPROVED) {
            markPaid(order, charge);
        } else if (advances && next == PaymentStatus.REFUNDED) {
            log.warn("Payment {} of order {} was refunded; the order stays {}", charge.id(), order.getId(),
                    order.getStatus());
        }
    }

    private void markPaid(Order order, GatewayPayment charge) {
        if (order.getStatus() != OrderStatus.PENDING) {
            log.error("Refund needed: payment {} approved for order {} which is {}", charge.id(),
                    order.getId(), order.getStatus());
        } else if (charge.amount() == null || charge.amount().compareTo(order.getTotal()) != 0
                || !CURRENCY.equals(charge.currency())) {
            log.error("Payment {} is {} {} but order {} costs {} {}", charge.id(), charge.amount(),
                    charge.currency(), order.getId(), order.getTotal(), CURRENCY);
        } else {
            order.setStatus(OrderStatus.PAID);
        }
    }

    private Optional<Payment> openRow(Integer orderId) {
        return payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId).stream()
                .filter(p -> p.getMpPaymentId() == null)
                .findFirst();
    }

    private static void requirePending(Order order) {
        if (order.getStatus() != OrderStatus.PENDING) {
            throw invalidStatus("El pedido no esta pendiente de pago");
        }
    }

    private static AppException invalidStatus(String message) {
        return new AppException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", message);
    }
}
```

- [ ] **Step 4: Run and see it pass** — `./mvnw -q test -Dtest=PaymentRecorderTest`, then `./mvnw -q test -Dtest=CoffeeVibesBackendApplicationTests` to check the property binding.
- [ ] **Step 5: Commit** — `git commit -m "feat(payments): process each charge exactly once"`

---

### Task 3: Mercado Pago adapter

**Files:**
- Create: `payments/gateway/{MercadoPagoGateway,MercadoPagoProperties}.java`
- Modify: `app/backend/pom.xml`, `application.yml`, `application-dev.yml`, `app/backend/src/test/resources/config/application.yml`
- Test: `payments/gateway/MercadoPagoGatewayTest.java` (same package, to reach the two mapping methods)

**Interfaces:**
- Consumes: Task 2 gateway types.
- Produces: `MercadoPagoProperties(String accessToken, String webhookSecret, boolean sandbox)`; a `PaymentGateway` bean.

- [ ] **Step 1: Add the dependency** to `pom.xml`, after `google-api-client`:

```xml
		<dependency>
			<groupId>com.mercadopago</groupId>
			<artifactId>sdk-java</artifactId>
			<version>3.7.0</version>
		</dependency>
```

- [ ] **Step 2: Write the failing test**

```java
package com.alfredontdev.coffeevibes.payments.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mercadopago.resources.payment.Payment;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MercadoPagoGatewayTest {

    @Test
    void buildsThePreferenceRequest() {
        var draft = new PreferenceDraft(5, List.of(new PreferenceDraft.Line("Latte", 2, new BigDecimal("6.00"))),
                Instant.parse("2026-12-26T12:00:00Z"), "http://front/pedidos/5");

        var request = MercadoPagoGateway.toRequest(draft);

        assertThat(request.getExternalReference()).isEqualTo("5");
        assertThat(request.getItems()).singleElement().satisfies(i -> {
            assertThat(i.getTitle()).isEqualTo("Latte");
            assertThat(i.getQuantity()).isEqualTo(2);
            assertThat(i.getUnitPrice()).isEqualByComparingTo("6.00");
            assertThat(i.getCurrencyId()).isEqualTo("PEN");
        });
        assertThat(request.getBackUrls().getSuccess()).isEqualTo("http://front/pedidos/5");
        assertThat(request.getBackUrls().getFailure()).isEqualTo("http://front/pedidos/5");
        assertThat(request.getBackUrls().getPending()).isEqualTo("http://front/pedidos/5");
        assertThat(request.getExpires()).isTrue();
        assertThat(request.getExpirationDateTo().toInstant()).isEqualTo(draft.expiresAt());
        assertThat(request.getPaymentMethods().getExcludedPaymentTypes())
                .extracting(t -> t.getId()).containsExactly("ticket", "atm");
        assertThat(request.getNotificationUrl()).isNull();
    }

    @ParameterizedTest
    @CsvSource(value = {"12,12", "abc,null", "null,null"}, nullValues = "null")
    void readsTheOrderFromTheExternalReference(String reference, Integer orderId) {
        Payment payment = mock(Payment.class);
        when(payment.getId()).thenReturn(99L);
        when(payment.getExternalReference()).thenReturn(reference);
        when(payment.getStatus()).thenReturn("approved");

        GatewayPayment mapped = MercadoPagoGateway.toGatewayPayment(payment);

        assertThat(mapped.id()).isEqualTo("99");
        assertThat(mapped.orderId()).isEqualTo(orderId);
    }

    @Test
    void failsClearlyWithoutAnAccessToken() {
        var gateway = new MercadoPagoGateway(new MercadoPagoProperties("", "", false));

        assertThatThrownBy(() -> gateway.searchPayments(1)).isInstanceOf(PaymentGatewayException.class)
                .hasMessage("MP_ACCESS_TOKEN no está configurado");
    }
}
```

- [ ] **Step 3: Run and see it fail** — `./mvnw -q test -Dtest=MercadoPagoGatewayTest`
- [ ] **Step 4: Implement**

`payments/gateway/MercadoPagoProperties.java`:

```java
package com.alfredontdev.coffeevibes.payments.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.mp")
public record MercadoPagoProperties(String accessToken, String webhookSecret, boolean sandbox) {}
```

`application.yml`, under `app:`:

```yaml
  mp:
    access-token: ${MP_ACCESS_TOKEN:}
    webhook-secret: ${MP_WEBHOOK_SECRET:}
    sandbox: false
```

`application-dev.yml`, under `app:`:

```yaml
  mp:
    sandbox: true
```

`src/test/resources/config/application.yml`, under `app:`. The empty token keeps a shell variable from reaching Mercado Pago:

```yaml
  mp:
    access-token: ""
    webhook-secret: test-webhook-secret
```

`payments/gateway/MercadoPagoGateway.java`:

```java
package com.alfredontdev.coffeevibes.payments.gateway;

import com.mercadopago.client.payment.PaymentClient;
import com.mercadopago.client.preference.PreferenceBackUrlsRequest;
import com.mercadopago.client.preference.PreferenceClient;
import com.mercadopago.client.preference.PreferenceItemRequest;
import com.mercadopago.client.preference.PreferencePaymentMethodsRequest;
import com.mercadopago.client.preference.PreferencePaymentTypeRequest;
import com.mercadopago.client.preference.PreferenceRequest;
import com.mercadopago.core.MPRequestOptions;
import com.mercadopago.exceptions.MPApiException;
import com.mercadopago.exceptions.MPException;
import com.mercadopago.net.MPSearchRequest;
import com.mercadopago.resources.payment.Payment;
import com.mercadopago.resources.preference.Preference;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class MercadoPagoGateway implements PaymentGateway {

    private static final int TIMEOUT_MS = 10_000;

    private final MercadoPagoProperties properties;

    public MercadoPagoGateway(MercadoPagoProperties properties) {
        this.properties = properties;
    }

    @Override
    public CreatedPreference createPreference(PreferenceDraft draft) {
        MPRequestOptions options = options();
        try {
            Preference preference = new PreferenceClient().create(toRequest(draft), options);
            return new CreatedPreference(preference.getId(), preference.getInitPoint(),
                    preference.getSandboxInitPoint());
        } catch (MPApiException e) {
            throw refused(e);
        } catch (MPException e) {
            throw new PaymentGatewayException("Mercado Pago no respondió", e);
        }
    }

    @Override
    public Optional<GatewayPayment> findPayment(long paymentId) {
        MPRequestOptions options = options();
        try {
            return Optional.of(toGatewayPayment(new PaymentClient().get(paymentId, options)));
        } catch (MPApiException e) {
            if (e.getStatusCode() == 404) {
                return Optional.empty();
            }
            throw refused(e);
        } catch (MPException e) {
            throw new PaymentGatewayException("Mercado Pago no respondió", e);
        }
    }

    @Override
    public List<GatewayPayment> searchPayments(Integer orderId) {
        MPRequestOptions options = options();
        MPSearchRequest request = MPSearchRequest.builder()
                .filters(Map.of("external_reference", String.valueOf(orderId),
                        "sort", "date_created", "criteria", "desc"))
                .limit(50)
                .offset(0)
                .build();
        try {
            return new PaymentClient().search(request, options).getResults().stream()
                    .map(MercadoPagoGateway::toGatewayPayment)
                    .toList();
        } catch (MPApiException e) {
            throw refused(e);
        } catch (MPException e) {
            throw new PaymentGatewayException("Mercado Pago no respondió", e);
        }
    }

    /** No notification_url: the webhook is configured in the Mercado Pago panel, which signs it. */
    static PreferenceRequest toRequest(PreferenceDraft draft) {
        List<PreferenceItemRequest> items = draft.lines().stream()
                .map(line -> PreferenceItemRequest.builder()
                        .title(line.title())
                        .quantity(line.quantity())
                        .unitPrice(line.unitPrice())
                        .currencyId("PEN")
                        .build())
                .toList();
        return PreferenceRequest.builder()
                .items(items)
                .externalReference(String.valueOf(draft.orderId()))
                .backUrls(PreferenceBackUrlsRequest.builder()
                        .success(draft.returnUrl())
                        .failure(draft.returnUrl())
                        .pending(draft.returnUrl())
                        .build())
                .expires(true)
                .expirationDateTo(draft.expiresAt().atOffset(ZoneOffset.UTC))
                // offline methods would let money arrive days after the order expired
                .paymentMethods(PreferencePaymentMethodsRequest.builder()
                        .excludedPaymentTypes(List.of(
                                PreferencePaymentTypeRequest.builder().id("ticket").build(),
                                PreferencePaymentTypeRequest.builder().id("atm").build()))
                        .build())
                .build();
    }

    static GatewayPayment toGatewayPayment(Payment payment) {
        return new GatewayPayment(String.valueOf(payment.getId()), orderId(payment.getExternalReference()),
                payment.getStatus(), payment.getTransactionAmount(), payment.getCurrencyId());
    }

    private static Integer orderId(String reference) {
        try {
            return reference == null ? null : Integer.valueOf(reference);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // the token goes with each request: the SDK's global setter is shared mutable state
    private MPRequestOptions options() {
        String token = properties.accessToken();
        if (token == null || token.isBlank()) {
            throw new PaymentGatewayException("MP_ACCESS_TOKEN no está configurado");
        }
        return MPRequestOptions.builder()
                .accessToken(token)
                .connectionTimeout(TIMEOUT_MS)
                .connectionRequestTimeout(TIMEOUT_MS)
                .socketTimeout(TIMEOUT_MS)
                .build();
    }

    private static PaymentGatewayException refused(MPApiException e) {
        String body = e.getApiResponse() == null ? "" : e.getApiResponse().getContent();
        return new PaymentGatewayException("Mercado Pago respondió " + e.getStatusCode() + ": " + body, e);
    }
}
```

If a builder or getter name differs in 3.7.0, look it up with `javap` on `~/.m2/repository/com/mercadopago/sdk-java/3.7.0/sdk-java-3.7.0.jar`; do not change the design.

- [ ] **Step 5: Run and see it pass** — `./mvnw -q test -Dtest=MercadoPagoGatewayTest`
- [ ] **Step 6: Commit** — `git commit -m "feat(payments): add the Mercado Pago adapter"`

---

### Task 4: Create preference, read and verify

**Files:**
- Create: `payments/dto/{CreatePreferenceRequest,PreferenceResponse,VerifyResponse}.java`, `payments/service/PaymentService.java`, `payments/controller/PaymentController.java`
- Test: `payments/PaymentServiceTest.java`, `payments/PaymentE2ETest.java`

**Interfaces:**
- Consumes: `PaymentRecorder`, `PaymentGateway`, `PaymentRepository`, `PaymentResponse.current`, `MercadoPagoProperties.sandbox()`.
- Produces: `PaymentService`: `PreferenceResponse createPreference(Integer userId, Integer orderId)`, `PaymentResponse get(Integer userId, Integer orderId)`, `VerifyResponse verify(Integer userId, Integer orderId)`, `void receive(long chargeId)` (used by Task 5).

- [ ] **Step 1: Write the failing tests**

`payments/PaymentServiceTest.java`:

```java
package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.payments.dto.VerifyResponse;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.MercadoPagoProperties;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGatewayException;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.payments.service.PaymentRecorder;
import com.alfredontdev.coffeevibes.payments.service.PaymentService;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock OrderRepository orders;
    @Mock PaymentRepository payments;
    @Mock PaymentRecorder recorder;
    @Mock PaymentGateway gateway;

    private PaymentService service;
    private Order order;

    @BeforeEach
    void setUp() {
        service = new PaymentService(orders, payments, recorder, gateway,
                new MercadoPagoProperties("t", "s", false));
        order = new Order();
        order.setId(1);
        order.setUserId(7);
        when(orders.findById(1)).thenReturn(Optional.of(order));
    }

    private void storedAttempt(PaymentStatus status) {
        Payment p = new Payment(1, BigDecimal.TEN);
        p.setStatus(status);
        when(payments.findByOrderIdOrderByCreatedAtAscIdAsc(1)).thenReturn(List.of(p));
    }

    private static GatewayPayment charge(String id, String status) {
        return new GatewayPayment(id, 1, status, BigDecimal.TEN, "PEN");
    }

    @Test
    void verifyAppliesEveryChargeAndReportsTheApprovedOne() {
        storedAttempt(PaymentStatus.PENDING);
        GatewayPayment newest = charge("2", "rejected");
        GatewayPayment oldest = charge("1", "approved");
        when(gateway.searchPayments(1)).thenReturn(List.of(newest, oldest));

        VerifyResponse result = service.verify(7, 1);

        verify(recorder).apply(oldest);
        verify(recorder).apply(newest);
        assertThat(result.status()).isEqualTo("APPROVED");
        assertThat(result.orderStatus()).isEqualTo("approved");
    }

    @Test
    void verifyWithoutChargesStaysPending() {
        storedAttempt(PaymentStatus.PENDING);
        when(gateway.searchPayments(1)).thenReturn(List.of());

        VerifyResponse result = service.verify(7, 1);

        assertThat(result.status()).isEqualTo("PENDING");
        assertThat(result.message()).isEqualTo("No se encontraron pagos en Mercado Pago");
    }

    @ParameterizedTest
    @CsvSource({"PAID,APPROVED,APPROVED", "DELIVERED,APPROVED,APPROVED", "PAID,PENDING,PAID",
            "CANCELLED,APPROVED,CANCELLED"})
    void verifyOfAProcessedOrderDoesNotAskTheProvider(OrderStatus orderStatus, PaymentStatus attempt,
                                                      String expected) {
        order.setStatus(orderStatus);
        if (orderStatus != OrderStatus.CANCELLED) {
            storedAttempt(attempt);
        }

        VerifyResponse result = service.verify(7, 1);

        assertThat(result.status()).isEqualTo(expected);
        assertThat(result.alreadyProcessed()).isTrue();
        verifyNoInteractions(gateway);
    }

    @Test
    void verifyWithoutAnyAttemptIsNotFound() {
        when(payments.findByOrderIdOrderByCreatedAtAscIdAsc(1)).thenReturn(List.of());

        assertThatThrownBy(() -> service.verify(7, 1))
                .hasMessage("No hay una preferencia de pago para este pedido");
    }

    @Test
    void providerFailuresBecomeContractErrors() {
        storedAttempt(PaymentStatus.PENDING);
        when(gateway.searchPayments(1)).thenThrow(new PaymentGatewayException("secret detail"));
        when(gateway.createPreference(any())).thenThrow(new PaymentGatewayException("secret detail"));

        assertThatThrownBy(() -> service.verify(7, 1)).isInstanceOfSatisfying(AppException.class, e -> {
            assertThat(e.status().value()).isEqualTo(502);
            assertThat(e.code()).isEqualTo("MP_ERROR");
            assertThat(e.getMessage()).isEqualTo("Error al consultar Mercado Pago");
        });
        assertThatThrownBy(() -> service.createPreference(7, 1)).isInstanceOfSatisfying(AppException.class, e -> {
            assertThat(e.status().value()).isEqualTo(500);
            assertThat(e.code()).isEqualTo("PAYMENT_ERROR");
            assertThat(e.getMessage()).isEqualTo("Error al crear la preferencia de pago");
        });
        verify(recorder, never()).savePreference(any(), any());
    }
}
```

`when(orders.findById(1))` is unused by `createPreference`, which goes through the mocked recorder; keep the test class free of `lenient()` unless Mockito reports an unnecessary stubbing.

`payments/PaymentE2ETest.java`:

```java
package com.alfredontdev.coffeevibes.payments;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.catalog.CatalogFixtures;
import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.payments.gateway.CreatedPreference;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Not @Transactional: each request must commit on its own, as in production. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class PaymentE2ETest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean PaymentGateway gateway;

    private User owner;
    private User stranger;
    private Category category;
    private Product muffin;

    @BeforeEach
    void setUp() {
        owner = users.save(new User("pay-owner@x.com", "Owner", "h"));
        stranger = users.save(new User("pay-stranger@x.com", "S", "h"));
        category = categories.save(CatalogFixtures.category("Pay E2E", "pay-e2e"));
        muffin = CatalogFixtures.product(category, "Muffin", "bebida", "4.50");
        muffin.setStock(10);
        muffin = products.save(muffin);
    }

    @AfterEach
    void cleanUp() {
        Object[] ids = {owner.getId(), stranger.getId()};
        String mine = "select \"id\" from \"Order\" where \"userId\" in (?, ?)";
        jdbc.update("delete from \"Payment\" where \"orderId\" in (" + mine + ")", ids);
        jdbc.update("delete from \"OrderItem\" where \"orderId\" in (" + mine + ")", ids);
        jdbc.update("delete from \"Order\" where \"userId\" in (?, ?)", ids);
        jdbc.update("delete from \"Product\" where \"id\" = ?", muffin.getId());
        jdbc.update("delete from \"Category\" where \"id\" = ?", category.getId());
        jdbc.update("delete from \"User\" where \"id\" in (?, ?)", ids);
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return request.header("Authorization",
                "Bearer " + jwt.generateToken(user.getId(), user.getEmail(), "CUSTOMER"));
    }

    private MockHttpServletRequestBuilder preference(User user, String body) {
        return as(user, post("/payments/create-preference").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int newOrder() throws Exception {
        String body = "{\"deliveryType\":\"LOCAL\",\"items\":[{\"productId\":" + muffin.getId() + ",\"quantity\":2}]}";
        String json = mvc.perform(as(owner, post("/orders").contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.data.id");
    }

    private int orderWithPreference() throws Exception {
        int id = newOrder();
        when(gateway.createPreference(any()))
                .thenReturn(new CreatedPreference("pref-1", "https://mp/init", "https://mp/sandbox"));
        mvc.perform(preference(owner, "{\"orderId\":" + id + "}")).andExpect(status().isOk());
        return id;
    }

    private String orderStatus(int id) {
        return jdbc.queryForObject("select \"status\"::text from \"Order\" where \"id\" = ?", String.class, id);
    }

    @Test
    void createPreferenceReturnsTheCheckoutUrls() throws Exception {
        int id = newOrder();
        when(gateway.createPreference(any()))
                .thenReturn(new CreatedPreference("pref-1", "https://mp/init", "https://mp/sandbox"));

        mvc.perform(preference(owner, "{\"orderId\":" + id + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Preferencia de pago creada"))
                .andExpect(jsonPath("$.data.preferenceId").value("pref-1"))
                .andExpect(jsonPath("$.data.initPoint").value("https://mp/sandbox")) // dev profile
                .andExpect(jsonPath("$.data.sandboxInitPoint").value("https://mp/sandbox"));

        mvc.perform(as(owner, get("/payments/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderId").value(id))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.mpPreferenceId").value("pref-1"))
                .andExpect(jsonPath("$.data.amount").value("9.00"));
    }

    @Test
    void createPreferenceChecksInputAndOwner() throws Exception {
        int id = newOrder();

        for (String body : new String[] {"{}", "{\"orderId\":\"abc\"}"}) {
            mvc.perform(preference(owner, body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.error.details[0].message").value("ID de pedido requerido"));
        }
        mvc.perform(preference(owner, "{\"orderId\":999999}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.message").value("Pedido no encontrado"));
        mvc.perform(preference(stranger, "{\"orderId\":" + id + "}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.message").value("No tienes permiso para pagar este pedido"));
        mvc.perform(post("/payments/create-preference").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void readingAPaymentChecksIdOwnerAndExistence() throws Exception {
        int id = newOrder();

        mvc.perform(as(owner, get("/payments/" + id)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.message").value("Pago no encontrado"));
        mvc.perform(as(stranger, get("/payments/" + id)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.message").value("No tienes permiso para ver este pago"));
        mvc.perform(as(owner, get("/payments/abc")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details[0].message").value("ID de pedido invalido"));
    }

    @Test
    void verifyPaysTheOrderOnceHoweverOftenItRuns() throws Exception {
        int id = orderWithPreference();
        when(gateway.searchPayments(id))
                .thenReturn(List.of(new GatewayPayment("e2e-1", id, "approved", new BigDecimal("9.00"), "PEN")));

        mvc.perform(as(owner, post("/payments/verify/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.orderStatus").value("approved"));
        mvc.perform(as(owner, post("/payments/verify/" + id)))
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.alreadyProcessed").value(true));

        org.assertj.core.api.Assertions.assertThat(orderStatus(id)).isEqualTo("PAID");
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "select count(*) from \"Payment\" where \"orderId\" = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void aRejectionKeepsTheOrderPendingAndTheStockReserved() throws Exception {
        int id = orderWithPreference();
        when(gateway.searchPayments(id))
                .thenReturn(List.of(new GatewayPayment("e2e-2", id, "rejected", new BigDecimal("9.00"), "PEN")));

        for (int i = 0; i < 2; i++) {
            mvc.perform(as(owner, post("/payments/verify/" + id)))
                    .andExpect(jsonPath("$.data.status").value("REJECTED"));
        }

        org.assertj.core.api.Assertions.assertThat(orderStatus(id)).isEqualTo("PENDING");
        org.assertj.core.api.Assertions.assertThat(products.findById(muffin.getId()).orElseThrow().getStock())
                .isEqualTo(8);
    }
}
```

- [ ] **Step 2: Run and see them fail** — `./mvnw -q test -Dtest="PaymentServiceTest,PaymentE2ETest"`
- [ ] **Step 3: Implement**

`payments/dto/CreatePreferenceRequest.java`:

```java
package com.alfredontdev.coffeevibes.payments.dto;

import jakarta.validation.constraints.NotNull;

public record CreatePreferenceRequest(@NotNull(message = "ID de pedido requerido") Integer orderId) {}
```

`payments/dto/PreferenceResponse.java`:

```java
package com.alfredontdev.coffeevibes.payments.dto;

public record PreferenceResponse(String preferenceId, String initPoint, String sandboxInitPoint) {}
```

`payments/dto/VerifyResponse.java`:

```java
package com.alfredontdev.coffeevibes.payments.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** "status" is a payment status, or the order status when nothing was asked to the provider. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record VerifyResponse(String status, String orderStatus, Boolean alreadyProcessed, String message) {}
```

`payments/service/PaymentService.java`:

```java
package com.alfredontdev.coffeevibes.payments.service;

import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.payments.dto.PaymentResponse;
import com.alfredontdev.coffeevibes.payments.dto.PreferenceResponse;
import com.alfredontdev.coffeevibes.payments.dto.VerifyResponse;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.gateway.CreatedPreference;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.MercadoPagoProperties;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGatewayException;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.alfredontdev.coffeevibes.shared.error.ForbiddenException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Not @Transactional: provider calls must not hold a connection or a row lock. */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final OrderRepository orders;
    private final PaymentRepository payments;
    private final PaymentRecorder recorder;
    private final PaymentGateway gateway;
    private final MercadoPagoProperties mercadoPago;

    public PaymentService(OrderRepository orders, PaymentRepository payments, PaymentRecorder recorder,
                          PaymentGateway gateway, MercadoPagoProperties mercadoPago) {
        this.orders = orders;
        this.payments = payments;
        this.recorder = recorder;
        this.gateway = gateway;
        this.mercadoPago = mercadoPago;
    }

    public PreferenceResponse createPreference(Integer userId, Integer orderId) {
        var draft = recorder.draft(orderId, userId);
        CreatedPreference preference = ask(() -> gateway.createPreference(draft),
                HttpStatus.INTERNAL_SERVER_ERROR, "PAYMENT_ERROR", "Error al crear la preferencia de pago");
        recorder.savePreference(orderId, preference.id());
        return new PreferenceResponse(preference.id(),
                mercadoPago.sandbox() ? preference.sandboxInitPoint() : preference.initPoint(),
                preference.sandboxInitPoint());
    }

    public PaymentResponse get(Integer userId, Integer orderId) {
        ownOrder(userId, orderId);
        return PaymentResponse.current(payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId))
                .orElseThrow(() -> new NotFoundException("Pago no encontrado"));
    }

    public VerifyResponse verify(Integer userId, Integer orderId) {
        Order order = ownOrder(userId, orderId);
        List<Payment> attempts = order.getStatus() == OrderStatus.CANCELLED ? List.of()
                : payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId);
        if (order.getStatus() != OrderStatus.PENDING) {
            boolean approved = attempts.stream().anyMatch(p -> p.getStatus() == PaymentStatus.APPROVED);
            // the frontend reads anything but APPROVED or PENDING as a rejection
            String status = approved ? PaymentStatus.APPROVED.name() : order.getStatus().name();
            return new VerifyResponse(status, null, true, null);
        }
        if (attempts.isEmpty()) {
            throw new NotFoundException("No hay una preferencia de pago para este pedido");
        }
        List<GatewayPayment> charges = fromProvider(() -> gateway.searchPayments(orderId));
        if (charges.isEmpty()) {
            return new VerifyResponse(PaymentStatus.PENDING.name(), null, null,
                    "No se encontraron pagos en Mercado Pago");
        }
        charges.reversed().forEach(recorder::apply); // oldest first, so the first attempt takes the open row
        GatewayPayment shown = charges.stream()
                .filter(c -> c.paymentStatus() == PaymentStatus.APPROVED)
                .findFirst()
                .orElse(charges.getFirst());
        return new VerifyResponse(shown.paymentStatus().name(), shown.status(), null, null);
    }

    /** Only the id comes from the caller; the charge itself is read from the provider. */
    public void receive(long chargeId) {
        fromProvider(() -> gateway.findPayment(chargeId)).ifPresent(recorder::apply);
    }

    private Order ownOrder(Integer userId, Integer orderId) {
        Order order = orders.findById(orderId).orElseThrow(() -> new NotFoundException("Pedido no encontrado"));
        if (!order.getUserId().equals(userId)) {
            throw new ForbiddenException("No tienes permiso para ver este pago");
        }
        return order;
    }

    private static <T> T fromProvider(Supplier<T> call) {
        return ask(call, HttpStatus.BAD_GATEWAY, "MP_ERROR", "Error al consultar Mercado Pago");
    }

    /** The provider's own message is logged, never returned. */
    private static <T> T ask(Supplier<T> call, HttpStatus status, String code, String message) {
        try {
            return call.get();
        } catch (PaymentGatewayException e) {
            log.error("Mercado Pago call failed", e);
            throw new AppException(status, code, message);
        }
    }
}
```

`payments/controller/PaymentController.java`:

```java
package com.alfredontdev.coffeevibes.payments.controller;

import com.alfredontdev.coffeevibes.payments.dto.CreatePreferenceRequest;
import com.alfredontdev.coffeevibes.payments.dto.PaymentResponse;
import com.alfredontdev.coffeevibes.payments.dto.PreferenceResponse;
import com.alfredontdev.coffeevibes.payments.dto.VerifyResponse;
import com.alfredontdev.coffeevibes.payments.service.PaymentService;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import com.alfredontdev.coffeevibes.shared.error.ErrorResponse;
import com.alfredontdev.coffeevibes.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/payments")
public class PaymentController {

    private final PaymentService service;

    public PaymentController(PaymentService service) {
        this.service = service;
    }

    @PostMapping("/create-preference")
    public ApiResponse<PreferenceResponse> createPreference(@Valid @RequestBody CreatePreferenceRequest request,
                                                            @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.createPreference(user.id(), request.orderId()), "Preferencia de pago creada");
    }

    @GetMapping("/{orderId}")
    public ApiResponse<PaymentResponse> get(@PathVariable Integer orderId,
                                            @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.get(user.id(), orderId));
    }

    @PostMapping("/verify/{orderId}")
    public ApiResponse<VerifyResponse> verify(@PathVariable Integer orderId,
                                              @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.verify(user.id(), orderId));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorResponse> handleBadId() {
        return invalid("orderId", "ID de pedido invalido");
    }

    /** The only body read here is create-preference, and Express answered any bad orderId this way. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> handleBadBody() {
        return invalid("orderId", "ID de pedido requerido");
    }

    private static ResponseEntity<ErrorResponse> invalid(String field, String message) {
        return ResponseEntity.badRequest().body(ErrorResponse.of("VALIDATION_ERROR", "Datos inválidos",
                List.of(new ErrorResponse.Detail(field, message))));
    }
}
```

- [ ] **Step 4: Run and see them pass** — `./mvnw -q test -Dtest="PaymentServiceTest,PaymentE2ETest"`
- [ ] **Step 5: Commit** — `git commit -m "feat(payments): create preferences, read and verify payments"`

---

### Task 5: Signed webhook and concurrency

**Files:**
- Create: `payments/service/WebhookSignature.java`
- Modify: `payments/controller/PaymentController.java`, `shared/security/SecurityConfig.java`
- Test: `payments/WebhookSignatureTest.java`, `payments/PaymentWebhookE2ETest.java`, `payments/PaymentConcurrencyE2ETest.java`

**Interfaces:**
- Consumes: `PaymentService.receive(long)`, `MercadoPagoProperties.webhookSecret()`, `PaymentRecorder.apply`, `OrderService.updateStatus`.
- Produces: `WebhookSignature.isValid(String signature, String requestId, String dataId)`.

- [ ] **Step 1: Write the failing tests**

`payments/WebhookSignatureTest.java`:

```java
package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.payments.gateway.MercadoPagoProperties;
import com.alfredontdev.coffeevibes.payments.service.WebhookSignature;
import org.junit.jupiter.api.Test;

class WebhookSignatureTest {

    // printf 'id:abc123;request-id:req-1;ts:1700000000;' | openssl dgst -sha256 -hmac test-secret
    private static final String SIGNED = sign("id:abc123;request-id:req-1;ts:1700000000;", "test-secret");

    private final WebhookSignature signature =
            new WebhookSignature(new MercadoPagoProperties("t", "test-secret", false));

    static String sign(String manifest, String secret) {
        try {
            var mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    "HmacSHA256"));
            return java.util.HexFormat.of()
                    .formatHex(mac.doFinal(manifest.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void acceptsTheDocumentedManifestWithTheIdInLowerCase() {
        assertThat(signature.isValid("ts=1700000000,v1=" + SIGNED, "req-1", "ABC123")).isTrue();
    }

    @Test
    void leavesOutTheMissingParts() {
        String header = "ts=5, v1=" + sign("id:9;ts:5;", "test-secret");

        assertThat(signature.isValid(header, null, "9")).isTrue();
    }

    @Test
    void rejectsAnythingElse() {
        assertThat(signature.isValid("ts=1700000000,v1=" + SIGNED, "req-2", "abc123")).isFalse();
        assertThat(signature.isValid("ts=1700000000,v1=00", "req-1", "abc123")).isFalse();
        assertThat(signature.isValid("v1=" + SIGNED, "req-1", "abc123")).isFalse();
        assertThat(signature.isValid("garbage", "req-1", "abc123")).isFalse();
        assertThat(signature.isValid(null, "req-1", "abc123")).isFalse();
    }

    @Test
    void rejectsEverythingWithoutASecret() {
        var unconfigured = new WebhookSignature(new MercadoPagoProperties("t", "", false));

        assertThat(unconfigured.isValid("ts=5,v1=" + SIGNED, "req-1", "abc123")).isFalse();
    }
}
```

`payments/PaymentWebhookE2ETest.java`:

```java
package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGatewayException;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class PaymentWebhookE2ETest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean PaymentGateway gateway;

    private int userId;
    private int orderId;

    @BeforeEach
    void setUp() {
        userId = jdbc.queryForObject("insert into \"User\" (\"email\") values ('pay-hook@x.com') returning \"id\"",
                Integer.class);
        orderId = jdbc.queryForObject("insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"total\") "
                + "values (?, 'LOCAL', 9.00, 9.00) returning \"id\"", Integer.class, userId);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from \"Payment\" where \"orderId\" = ?", orderId);
        jdbc.update("delete from \"Order\" where \"id\" = ?", orderId);
        jdbc.update("delete from \"User\" where \"id\" = ?", userId);
    }

    private static MockHttpServletRequestBuilder notice(String type, String dataId) {
        String manifest = "id:" + dataId + ";request-id:req-1;ts:5;";
        return post("/payments/webhook").queryParam("type", type).queryParam("data.id", dataId)
                .header("x-request-id", "req-1")
                .header("x-signature", "ts=5,v1=" + WebhookSignatureTest.sign(manifest, "test-webhook-secret"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"" + type + "\",\"data\":{\"id\":\"" + dataId + "\"}}");
    }

    private String orderStatus() {
        return jdbc.queryForObject("select \"status\"::text from \"Order\" where \"id\" = ?", String.class, orderId);
    }

    @Test
    void aRepeatedSignedNoticePaysTheOrderOnce() throws Exception {
        when(gateway.findPayment(501L)).thenReturn(Optional.of(
                new GatewayPayment("501", orderId, "approved", new BigDecimal("9.00"), "PEN")));

        for (int i = 0; i < 3; i++) {
            mvc.perform(notice("payment", "501"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true));
        }

        assertThat(orderStatus()).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("select count(*) from \"Payment\" where \"orderId\" = ?", Integer.class,
                orderId)).isEqualTo(1);
    }

    @Test
    void unsignedOrForgedNoticesAreRejected() throws Exception {
        mvc.perform(post("/payments/webhook").queryParam("type", "payment").queryParam("data.id", "501"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
        mvc.perform(post("/payments/webhook").queryParam("type", "payment").queryParam("data.id", "501")
                        .header("x-signature", "ts=5,v1=deadbeef"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(gateway);
        assertThat(orderStatus()).isEqualTo("PENDING");
    }

    @Test
    void noticesWeCannotUseAreAcknowledged() throws Exception {
        when(gateway.findPayment(502L)).thenReturn(Optional.empty());

        mvc.perform(notice("merchant_order", "501")).andExpect(status().isOk());
        mvc.perform(notice("payment", "not-a-number")).andExpect(status().isOk());
        mvc.perform(notice("payment", "502")).andExpect(status().isOk());

        assertThat(orderStatus()).isEqualTo("PENDING");
    }

    @Test
    void aProviderFailureAsksForARetry() throws Exception {
        when(gateway.findPayment(503L)).thenThrow(new PaymentGatewayException("down"));

        mvc.perform(notice("payment", "503"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.code").value("MP_ERROR"));
    }
}
```

`payments/PaymentConcurrencyE2ETest.java`:

```java
package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.service.OrderService;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.service.PaymentRecorder;
import com.alfredontdev.coffeevibes.shared.error.BadRequestException;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Not @Transactional on purpose: the race only exists across real, concurrent transactions. */
@SpringBootTest
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class PaymentConcurrencyE2ETest {

    private static final int ROUNDS = 10;

    @Autowired PaymentRecorder recorder;
    @Autowired OrderService orderService;
    @Autowired JdbcTemplate jdbc;

    private int userId;
    private final List<Integer> orderIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        userId = jdbc.queryForObject("insert into \"User\" (\"email\") values ('pay-race@x.com') returning \"id\"",
                Integer.class);
    }

    @AfterEach
    void cleanUp() {
        for (Integer id : orderIds) {
            jdbc.update("delete from \"Payment\" where \"orderId\" = ?", id);
            jdbc.update("delete from \"Order\" where \"id\" = ?", id);
        }
        jdbc.update("delete from \"User\" where \"id\" = ?", userId);
    }

    private int newOrder() {
        int id = jdbc.queryForObject("insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"total\") "
                + "values (?, 'LOCAL', 9.00, 9.00) returning \"id\"", Integer.class, userId);
        jdbc.update("insert into \"Payment\" (\"orderId\", \"mpPreferenceId\", \"amount\") values (?, 'p', 9.00)", id);
        orderIds.add(id);
        return id;
    }

    private static GatewayPayment approved(int orderId) {
        return new GatewayPayment("race-" + orderId, orderId, "approved", new BigDecimal("9.00"), "PEN");
    }

    private static void together(Runnable... actions) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(actions.length);
        try {
            CyclicBarrier barrier = new CyclicBarrier(actions.length);
            List<Future<?>> running = new ArrayList<>();
            for (Runnable action : actions) {
                running.add(pool.submit(() -> {
                    barrier.await();
                    action.run();
                    return null;
                }));
            }
            for (Future<?> f : running) f.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    private String orderStatus(int id) {
        return jdbc.queryForObject("select \"status\"::text from \"Order\" where \"id\" = ?", String.class, id);
    }

    private int rows(int orderId) {
        return jdbc.queryForObject("select count(*) from \"Payment\" where \"orderId\" = ?", Integer.class, orderId);
    }

    @Test
    void theSameChargeArrivingTwiceAtOnceIsStoredOnce() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            int id = newOrder();

            together(() -> recorder.apply(approved(id)), () -> recorder.apply(approved(id)));

            assertThat(rows(id)).as("round %d", round).isEqualTo(1);
            assertThat(orderStatus(id)).isEqualTo("PAID");
        }
    }

    @Test
    void anApprovalRacingACancellationNeverPaysACancelledOrder() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            int id = newOrder();
            boolean[] cancelled = {false};

            together(() -> recorder.apply(approved(id)), () -> {
                try {
                    orderService.updateStatus(id, OrderStatus.CANCELLED);
                    cancelled[0] = true;
                } catch (BadRequestException alreadyPaid) {
                    // the approval won
                }
            });

            assertThat(orderStatus(id)).as("round %d", round).isEqualTo(cancelled[0] ? "CANCELLED" : "PAID");
            assertThat(jdbc.queryForObject("select \"status\"::text from \"Payment\" where \"orderId\" = ?",
                    String.class, id)).isEqualTo("APPROVED");
        }
    }
}
```

- [ ] **Step 2: Run and see them fail** — `./mvnw -q test -Dtest="Webhook*Test,PaymentWebhookE2ETest,PaymentConcurrencyE2ETest"`. The concurrency test may already pass; to see it fail, temporarily change `findForUpdateById` to `findById` in `PaymentRecorder.apply`, run it, and restore.
- [ ] **Step 3: Implement**

`payments/service/WebhookSignature.java`:

```java
package com.alfredontdev.coffeevibes.payments.service;

import com.alfredontdev.coffeevibes.payments.gateway.MercadoPagoProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Checks Mercado Pago's "x-signature: ts=...,v1=..." header. The age of "ts" is not checked: replaying a
 * notice has no effect, because the charge is always read from the provider and applied once.
 */
@Component
public class WebhookSignature {

    private static final String ALGORITHM = "HmacSHA256";

    private final MercadoPagoProperties properties;

    public WebhookSignature(MercadoPagoProperties properties) {
        this.properties = properties;
    }

    public boolean isValid(String signature, String requestId, String dataId) {
        String secret = properties.webhookSecret();
        if (signature == null || secret == null || secret.isBlank()) {
            return false;
        }
        Map<String, String> parts = new HashMap<>();
        for (String part : signature.split(",")) {
            String[] pair = part.split("=", 2);
            if (pair.length == 2) {
                parts.put(pair[0].strip(), pair[1].strip());
            }
        }
        String ts = parts.get("ts");
        String sent = parts.get("v1");
        if (ts == null || sent == null) {
            return false;
        }
        StringBuilder manifest = new StringBuilder();
        if (dataId != null) {
            manifest.append("id:").append(dataId.toLowerCase(Locale.ROOT)).append(';');
        }
        if (requestId != null) {
            manifest.append("request-id:").append(requestId).append(';');
        }
        manifest.append("ts:").append(ts).append(';');
        // constant time: a plain equals would leak how much of the signature matched
        return MessageDigest.isEqual(hmac(secret, manifest.toString()).getBytes(StandardCharsets.UTF_8),
                sent.getBytes(StandardCharsets.UTF_8));
    }

    private static String hmac(String secret, String manifest) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(manifest.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }
}
```

`PaymentController`: inject `WebhookSignature signature` next to the service and add:

```java
    /** Public: authenticated by signature. Any non-2xx answer makes Mercado Pago retry. */
    @PostMapping("/webhook")
    public ApiResponse<Void> webhook(
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "data.id", required = false) String dataId,
            @RequestHeader(name = "x-signature", required = false) String xSignature,
            @RequestHeader(name = "x-request-id", required = false) String requestId) {
        if (!signature.isValid(xSignature, requestId, dataId)) {
            throw new UnauthorizedException("Firma inválida");
        }
        if ("payment".equals(type) && dataId != null && dataId.matches("\\d{1,18}")) {
            service.receive(Long.parseLong(dataId));
        }
        return new ApiResponse<>(true, null, null, null);
    }
```

`SecurityConfig`, after the `/auth/*` `permitAll` line:

```java
                .requestMatchers(HttpMethod.POST, "/payments/webhook").permitAll() // signed, checked in the controller
```

- [ ] **Step 4: Run and see them pass** — same command as Step 2.
- [ ] **Step 5: Commit** — `git commit -m "feat(payments): accept signed webhooks"`

---

### Task 6: Expiry of unpaid orders

**Files:**
- Create: `payments/service/PendingOrderExpiry.java`
- Modify: `orders/repository/OrderRepository.java`, `CoffeeVibesBackendApplication.java`
- Test: `payments/PendingOrderExpiryTest.java`, `payments/PendingOrderExpiryE2ETest.java`

**Interfaces:**
- Consumes: `OrderService.updateStatus(Integer, OrderStatus)` (locks, checks `PENDING`, returns the stock; throws `BadRequestException` otherwise), `PaymentRecorder.apply`, `PaymentGateway.searchPayments`, `PaymentRepository.existsByOrderId`, `PaymentProperties.orderTtl`.
- Produces: `OrderRepository.findIdsByStatusCreatedBefore(OrderStatus, Instant)`, `PendingOrderExpiry.run()`.

- [ ] **Step 1: Write the failing tests**

`payments/PendingOrderExpiryTest.java`:

```java
package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.orders.service.OrderService;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGatewayException;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.payments.service.PaymentProperties;
import com.alfredontdev.coffeevibes.payments.service.PaymentRecorder;
import com.alfredontdev.coffeevibes.payments.service.PendingOrderExpiry;
import com.alfredontdev.coffeevibes.shared.error.BadRequestException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PendingOrderExpiryTest {

    @Mock OrderRepository orders;
    @Mock PaymentRepository payments;
    @Mock OrderService orderService;
    @Mock PaymentRecorder recorder;
    @Mock PaymentGateway gateway;

    private PendingOrderExpiry expiry;

    @BeforeEach
    void setUp() {
        expiry = new PendingOrderExpiry(orders, payments, orderService, recorder, gateway,
                new PaymentProperties(Duration.ofMinutes(60), "http://front"));
    }

    private void expired(Integer... ids) {
        when(orders.findIdsByStatusCreatedBefore(eq(OrderStatus.PENDING), any())).thenReturn(List.of(ids));
    }

    private static GatewayPayment charge(String status) {
        return new GatewayPayment("1", 1, status, BigDecimal.TEN, "PEN");
    }

    @Test
    void waitsTheTtlPlusFifteenMinutes() {
        expired();

        expiry.run();

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(orders).findIdsByStatusCreatedBefore(eq(OrderStatus.PENDING), cutoff.capture());
        assertThat(Duration.between(cutoff.getValue(), Instant.now()))
                .isBetween(Duration.ofMinutes(75), Duration.ofMinutes(76));
    }

    @Test
    void cancelsWithoutAskingWhenThereWasNoAttempt() {
        expired(1);

        expiry.run();

        verify(orderService).updateStatus(1, OrderStatus.CANCELLED);
        verifyNoInteractions(gateway);
    }

    @ParameterizedTest
    @CsvSource({"approved,false", "in_process,false", "rejected,true"})
    void dependsOnWhatTheProviderSays(String status, boolean cancelled) {
        expired(1);
        when(payments.existsByOrderId(1)).thenReturn(true);
        when(gateway.searchPayments(1)).thenReturn(List.of(charge(status)));

        expiry.run();

        verify(recorder).apply(charge(status));
        verify(orderService, org.mockito.Mockito.times(cancelled ? 1 : 0)).updateStatus(1, OrderStatus.CANCELLED);
    }

    @Test
    void aFailureLeavesThatOrderAndGoesOnWithTheRest() {
        expired(1, 2, 3);
        when(payments.existsByOrderId(1)).thenReturn(true);
        when(gateway.searchPayments(1)).thenThrow(new PaymentGatewayException("down"));
        when(orderService.updateStatus(2, OrderStatus.CANCELLED)).thenThrow(new BadRequestException("paid"));

        expiry.run();

        verify(orderService, never()).updateStatus(1, OrderStatus.CANCELLED);
        verify(orderService).updateStatus(3, OrderStatus.CANCELLED);
    }
}
```

`payments/PendingOrderExpiryE2ETest.java`:

```java
package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.payments.service.PendingOrderExpiry;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class PendingOrderExpiryE2ETest {

    @Autowired PendingOrderExpiry expiry;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean PaymentGateway gateway;

    private int userId;
    private int categoryId;
    private int productId;

    @BeforeEach
    void setUp() {
        userId = jdbc.queryForObject("insert into \"User\" (\"email\") values ('pay-expiry@x.com') returning \"id\"",
                Integer.class);
        categoryId = jdbc.queryForObject("insert into \"Category\" (\"name\", \"slug\") "
                + "values ('Expiry', 'expiry') returning \"id\"", Integer.class);
        productId = jdbc.queryForObject("insert into \"Product\" (\"name\", \"categoryId\", \"productType\", "
                + "\"basePrice\", \"stock\") values ('Muffin', ?, 'bebida', 4.50, 3) returning \"id\"",
                Integer.class, categoryId);
    }

    @AfterEach
    void cleanUp() {
        String mine = "select \"id\" from \"Order\" where \"userId\" = ?";
        jdbc.update("delete from \"OrderItem\" where \"orderId\" in (" + mine + ")", userId);
        jdbc.update("delete from \"Order\" where \"userId\" = ?", userId);
        jdbc.update("delete from \"Product\" where \"id\" = ?", productId);
        jdbc.update("delete from \"Category\" where \"id\" = ?", categoryId);
        jdbc.update("delete from \"User\" where \"id\" = ?", userId);
    }

    private int orderAged(int minutes) {
        int id = jdbc.queryForObject("insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"total\", "
                + "\"createdAt\") values (?, 'LOCAL', 9.00, 9.00, now() - make_interval(mins => ?)) returning \"id\"",
                Integer.class, userId, minutes);
        jdbc.update("insert into \"OrderItem\" (\"orderId\", \"productId\", \"productName\", \"quantity\", "
                + "\"unitPrice\", \"totalPrice\") values (?, ?, 'Muffin', 2, 4.50, 9.00)", id, productId);
        return id;
    }

    private String orderStatus(int id) {
        return jdbc.queryForObject("select \"status\"::text from \"Order\" where \"id\" = ?", String.class, id);
    }

    @Test
    void cancelsOnlyOldOrdersAndReturnsTheirStockOnce() {
        int old = orderAged(120);
        int recent = orderAged(70);

        expiry.run();
        expiry.run();

        assertThat(orderStatus(old)).isEqualTo("CANCELLED");
        assertThat(orderStatus(recent)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select \"stock\" from \"Product\" where \"id\" = ?", Integer.class,
                productId)).isEqualTo(5);
    }
}
```

- [ ] **Step 2: Run and see them fail** — `./mvnw -q test -Dtest="PendingOrderExpiry*"`
- [ ] **Step 3: Implement**

`OrderRepository` (imports `OrderStatus`, `java.time.Instant`):

```java
    @Query("select o.id from Order o where o.status = :status and o.createdAt < :cutoff order by o.id")
    List<Integer> findIdsByStatusCreatedBefore(@Param("status") OrderStatus status, @Param("cutoff") Instant cutoff);
```

`CoffeeVibesBackendApplication`: add `@EnableScheduling` (`org.springframework.scheduling.annotation.EnableScheduling`).

`payments/service/PendingOrderExpiry.java`:

```java
package com.alfredontdev.coffeevibes.payments.service;

import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.orders.service.OrderService;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.shared.error.BadRequestException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Cancels orders nobody paid, so they stop holding stock. */
@Component
public class PendingOrderExpiry {

    /** Margin after the checkout link expires, for a charge made at the last minute. */
    private static final Duration GRACE = Duration.ofMinutes(15);
    private static final Logger log = LoggerFactory.getLogger(PendingOrderExpiry.class);

    private final OrderRepository orders;
    private final PaymentRepository payments;
    private final OrderService orderService;
    private final PaymentRecorder recorder;
    private final PaymentGateway gateway;
    private final PaymentProperties properties;

    public PendingOrderExpiry(OrderRepository orders, PaymentRepository payments, OrderService orderService,
                              PaymentRecorder recorder, PaymentGateway gateway, PaymentProperties properties) {
        this.orders = orders;
        this.payments = payments;
        this.orderService = orderService;
        this.recorder = recorder;
        this.gateway = gateway;
        this.properties = properties;
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT5M")
    public void run() {
        Instant cutoff = Instant.now().minus(properties.orderTtl()).minus(GRACE);
        for (Integer id : orders.findIdsByStatusCreatedBefore(OrderStatus.PENDING, cutoff)) {
            try {
                if (!moneyMayBeOnTheWay(id)) {
                    orderService.updateStatus(id, OrderStatus.CANCELLED);
                    log.info("Order {} expired unpaid", id);
                }
            } catch (BadRequestException e) {
                log.debug("Order {} stopped being pending", id);
            } catch (RuntimeException e) {
                log.warn("Could not expire order {}, will retry", id, e);
            }
        }
    }

    /** Asks the provider about orders that reached checkout, applying whatever it reports. */
    private boolean moneyMayBeOnTheWay(Integer orderId) {
        if (!payments.existsByOrderId(orderId)) {
            return false;
        }
        List<GatewayPayment> charges = gateway.searchPayments(orderId);
        charges.reversed().forEach(recorder::apply);
        return charges.stream().map(GatewayPayment::paymentStatus)
                .anyMatch(s -> s == PaymentStatus.APPROVED || s == PaymentStatus.PENDING);
    }
}
```

- [ ] **Step 4: Run and see them pass** — `./mvnw -q test -Dtest="PendingOrderExpiry*"`, then the whole suite `./mvnw -q test`.
- [ ] **Step 5: Commit** — `git commit -m "feat(payments): cancel orders that stay unpaid"`

---

### Task 7: Version and documentation

**Files:**
- Modify: `app/backend/pom.xml`, `shared/config/OpenApiConfig.java`, `app/backend/.env.example`, `README.md`, `CLAUDE.md`, `docs/pendientes.md`, `docs/cambios-frontend.md`, `docs/superpowers/specs/2026-12-26-payments-module-design.md`

- [ ] **Step 1: Version** `3.0.0-beta.1` in `pom.xml` (the project `<version>`) and in `OpenApiConfig`.
- [ ] **Step 2: `.env.example`** — replace the Mercado Pago and URL blocks with:

```properties
# Mercado Pago
MP_ACCESS_TOKEN=
# Clave secreta del webhook, en el panel de Mercado Pago. Sin ella el webhook responde 401.
MP_WEBHOOK_SECRET=
# Tiempo para pagar antes de que el pedido se cancele
ORDER_PAYMENT_TTL=60m

# Google
GOOGLE_CLIENT_ID=

# URLs
FRONTEND_URL=http://localhost:3001
CORS_ORIGIN=http://localhost:3001
```

- [ ] **Step 3: `README.md`**
  - Version `3.0.0-beta.1`; stage 6 `Completada`; add `payments/` to the folder tree and Mercado Pago to the stack.
  - API table: `POST /payments/create-preference`, `GET /payments/{orderId}`, `POST /payments/verify/{orderId}` (authenticated, order owner) and `POST /payments/webhook` (public, signed).
  - One paragraph: each charge is processed once; a rejection keeps the stock reserved; unpaid orders are cancelled after `ORDER_PAYMENT_TTL` plus 15 minutes; a charge for a cancelled or already paid order is logged for manual refund.
  - Variables table: add `MP_ACCESS_TOKEN`, `MP_WEBHOOK_SECRET`, `ORDER_PAYMENT_TTL`, `FRONTEND_URL`; remove the sentence that leaves them for later and any mention of `MP_PUBLIC_KEY` and `BACKEND_URL`.
  - How to set up the webhook: in the Mercado Pago panel, Tus integraciones, Webhooks, event "Pagos", URL `https://<backend>/api/payments/webhook`, then copy the secret into `MP_WEBHOOK_SECRET`. Locally no notice arrives; the "Ya pagué, verificar" button covers it.
- [ ] **Step 4: `CLAUDE.md`** — mark stage 6 `**Listo.**` with a link to this plan; in "Base de datos", replace `MP_PUBLIC_KEY` and `BACKEND_URL` in the env var list with `MP_WEBHOOK_SECRET` and `ORDER_PAYMENT_TTL`.
- [ ] **Step 5: `docs/pendientes.md`** — check each open item against the code.
  - Move to "Resueltos", with the commit: the six items of "Para la etapa `payments`".
  - Keep open and reword: `POST /orders` without `Idempotency-Key` (expiry now frees the stock of duplicates; revisit before production).
  - Add under "Para el cut-over a producción": the Mercado Pago adapter and the webhook signature have never run against Mercado Pago (test with sandbox credentials, including that `ticket` and `atm` are accepted for Peru); a second approved charge is only visible in the log and the Mercado Pago panel; a refund or chargeback does not change the order; an order meant to be paid at the counter is also cancelled after the TTL; the expiry job runs on every instance (safe because of the row lock, but it repeats the Mercado Pago queries).
  - Update "Última revisión".
- [ ] **Step 6: `docs/cambios-frontend.md`**
  - In "Al probar contra Spring", replace the "Pagos" bullet with: run a sandbox payment end to end; `verify` now answers `APPROVED` for an already paid order; unpaid orders turn `CANCELLED` after 75 minutes (changes 1 to 3 cover how they look).
  - Add to "Recomendados": the order detail polls `verify` every 5 seconds while pending, and each call queries Mercado Pago (`components/store/order-detail-view.tsx`; poll less often and stop after a few minutes); the checkout opens Mercado Pago with `window.open` after an `await`, which browsers may block (`components/store/checkout-view.tsx`).
  - Update "Última revisión".
- [ ] **Step 7: Spec** — set `**Estado:** Aprobado e implementado`.
- [ ] **Step 8: Verify** — `./mvnw -q test`; all green.
- [ ] **Step 9: Two commits** — first `pom.xml` and `OpenApiConfig.java` as `chore: bump backend to 3.0.0-beta.1`, then the documentation as `docs: document the payments module`.

---

## Final review

Whole-branch review against the spec, then report to the user. Do not push, merge or tag.
