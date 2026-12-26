# Orders Module Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Steps use checkbox (`- [ ]`) syntax. Before writing Java, invoke the skills `spring-boot-pro` and `ponytail`.

**Goal:** `GET/POST /api/orders` and `PATCH /api/orders/{id}/status` in Spring Boot with the Express contract and safe stock handling.

**Architecture:** New package `orders/` (entity, repository, dto, service, controller), mirroring `addresses/`. Stock moves only through conditional bulk `UPDATE` statements on `Product`. Order history is read from the copy columns, never from the live address, modifier or size.

**Tech Stack:** Java 21, Spring Boot 4.2.1, Spring Data JPA, PostgreSQL (Flyway V1 already has every table; no new migration), JUnit 5, Mockito, MockMvc, Testcontainers.

**Spec:** `docs/superpowers/specs/2026-12-26-orders-module-design.md` (read it first).

## Global Constraints

- Branch `feat/orders`. Conventional Commits, **no `Co-Authored-By` or any attribution line**. No push, merge or tag.
- Base package `com.alfredontdev.coffeevibes`. Paths below are relative to `app/backend/src/{main,test}/java/com/alfredontdev/coffeevibes/`.
- Run from `app/backend` with `JAVA_HOME=C:\Users\Alfredo\.jdks\corretto-21.0.12`; Docker must be running. Command: `./mvnw -q test -Dtest=ClassName`.
- Spanish API messages are copied literally from this plan.
- Money is `BigDecimal`, `precision = 10, scale = 2`, serialized as a string with two decimals. Delivery fee `5.00`.
- TDD: run each new test and see it fail before implementing.
- Do not modify `app/frontend` or `app/legacy-backend-express`.
- Entities use quoted identifiers and the standard physical naming strategy: field names equal column names.
- E2E and concurrency tests are not `@Transactional` and delete only the rows they create.

---

### Task 1: Entities, repositories and stock queries

**Files:**
- Create: `orders/entity/{OrderStatus,DeliveryType,Order,OrderItem,OrderItemModifier}.java`, `orders/repository/OrderRepository.java`
- Modify: `catalog/repository/ProductRepository.java`, `catalog/entity/Product.java` (add `@BatchSize(size = 50)` on the class, so lazy product proxies load in batches)
- Test: `orders/OrderRepositoryTest.java`

**Interfaces — produces:**
- `ProductRepository.takeStock(Integer id, int quantity, Instant now): int` (1 = taken, 0 = inactive, missing or not enough)
- `ProductRepository.returnStock(Integer id, int quantity, Instant now): int`
- `OrderRepository.findAllByOrderByCreatedAtDescIdDesc()`, `findByUserIdOrderByCreatedAtDescIdDesc(Integer)`, `findForUpdateById(Integer)`
- `Order`, `OrderItem`, `OrderItemModifier` with Lombok getters and setters

- [ ] **Step 1: Write the failing test** — `@DataJpaTest` with the same annotations as `addresses/AddressRepositoryTest`. Build a category and product with `CatalogFixtures`. Cover:
  - `takeStockOnlyWhenThereIsEnough`: stock 3; `takeStock(id, 2, now)` returns 1; `takeStock(id, 2, now)` returns 0; reloaded stock is 1.
  - `takeStockIgnoresInactiveProducts`: inactive product with stock 5 returns 0.
  - `returnStockAddsEvenWhenInactive`: inactive product, stock 0, `returnStock(id, 2, now)` returns 1 and stock is 2.
  - `savesAnOrderWithItsLinesAndListsNewestFirst`: save a user and two `LOCAL` orders, one with an item carrying a modifier; `em.flush(); em.clear();` then `findByUserIdOrderByCreatedAtDescIdDesc` returns the newer first, and the older one has one item with one modifier; another user's list is empty.

- [ ] **Step 2: Run it** — `./mvnw -q test -Dtest=OrderRepositoryTest`; expect compilation failure.

- [ ] **Step 3: Implement**

```java
public enum DeliveryType { DELIVERY, LOCAL }

/** Declaration order is the lifecycle: the service compares ordinals. CANCELLED stays last. */
public enum OrderStatus { PENDING, PAID, PREPARING, READY, DELIVERED, CANCELLED }
```

```java
@Entity
@Getter
@Setter
@NoArgsConstructor
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, updatable = false)
    private Integer userId;

    private Integer addressId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false, updatable = false)
    private DeliveryType deliveryType;

    private String deliveryStreet;
    private String deliveryCity;
    private String deliveryReference;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private OrderStatus status = OrderStatus.PENDING;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal subtotal;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal deliveryFee;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal total;

    private String notes;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL)
    @OrderBy("id")
    @BatchSize(size = 50)
    private List<OrderItem> items = new ArrayList<>();

    public void addItem(OrderItem item) {
        item.setOrder(this);
        items.add(item);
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

`OrderItem` (`createdAt` has a database default and is not mapped):

```java
@Entity
@Getter
@Setter
@NoArgsConstructor
public class OrderItem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "orderId", nullable = false)
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "productId", nullable = false)
    private Product product;

    private Integer productSizeId;

    @Column(nullable = false)
    private String productName;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    private Size size;

    @Column(nullable = false)
    private Integer quantity;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal unitPrice;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal totalPrice;

    @OneToMany(mappedBy = "orderItem", cascade = CascadeType.ALL)
    @OrderBy("id")
    @BatchSize(size = 50)
    private List<OrderItemModifier> modifiers = new ArrayList<>();

    public void addModifier(OrderItemModifier modifier) {
        modifier.setOrderItem(this);
        modifiers.add(modifier);
    }
}
```

`OrderItemModifier`: same annotations; fields `id`, `@ManyToOne(LAZY) @JoinColumn(name = "orderItemId") OrderItem orderItem`, `Integer modifierId`, `String modifierName`, `BigDecimal extraPrice` (all `nullable = false`); constructor `OrderItemModifier(Integer modifierId, String modifierName, BigDecimal extraPrice)` plus `@NoArgsConstructor`.

```java
public interface OrderRepository extends JpaRepository<Order, Integer> {

    List<Order> findAllByOrderByCreatedAtDescIdDesc();

    List<Order> findByUserIdOrderByCreatedAtDescIdDesc(Integer userId);

    /** Serializes status changes, so two cancellations cannot return the stock twice. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findForUpdateById(@Param("id") Integer id);
}
```

Add to `ProductRepository`:

```java
    /**
     * Check and decrement in one statement, so concurrent orders cannot oversell. It clears the persistence
     * context: products loaded before the call are detached and re-read with the new stock.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Product p set p.stock = p.stock - :quantity, p.updatedAt = :now "
            + "where p.id = :id and p.isActive = true and p.stock >= :quantity")
    int takeStock(@Param("id") Integer id, @Param("quantity") int quantity, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("update Product p set p.stock = p.stock + :quantity, p.updatedAt = :now where p.id = :id")
    int returnStock(@Param("id") Integer id, @Param("quantity") int quantity, @Param("now") Instant now);
```

- [ ] **Step 4: Run** `./mvnw -q test -Dtest=OrderRepositoryTest` — PASS.
- [ ] **Step 5: Commit** `feat(orders): add order entities and atomic stock updates`

---

### Task 2: Create and read orders

**Files:**
- Create: `orders/dto/{CreateOrderRequest,OrderResponse}.java`, `orders/service/{OrderService,OrderMapper}.java`, `orders/controller/OrderController.java`
- Modify: `shared/error/BadRequestException.java`, `catalog/dto/ProductResponse.java`
- Test: `orders/OrderServiceTest.java`, `orders/OrderE2ETest.java`

**Interfaces:**
- Consumes Task 1.
- Produces `OrderService.list(AuthenticatedUser)`, `get(Integer id, AuthenticatedUser)`, `create(Integer userId, CreateOrderRequest)`; `OrderMapper.flat(Order)` used by Task 3; `OrderService.notFound()`.

- [ ] **Step 1: Write the failing tests.**

`OrderServiceTest` (Mockito, mocks of `OrderRepository`, `ProductRepository`, `AddressRepository`, `UserRepository`, `OrderMapper`; capture the saved `Order`; `lenient()` stubs where needed):
  - `pricesComeFromTheServer`: size price 6.00 + modifier 1.50, quantity 2, plus a plain line 4.50 × 1, `DELIVERY` → `unitPrice` 6.00, `totalPrice` 15.00, `subtotal` 19.50, `deliveryFee` 5.00, `total` 24.50; copied `productName`, `size`, `modifierName`, street, city, reference.
  - `linesOfTheSameProductTakeStockOnce`: two lines of product 1 (2 and 3) → `takeStock(eq(1), eq(5), any())` once.
  - `hugeQuantitiesDoNotOverflowIntoNegativeStock`: two lines with `Integer.MAX_VALUE` → `takeStock(eq(1), eq(Integer.MAX_VALUE), any())`.
  - `insufficientStockIsReported`: `takeStock` returns 0 → `AppException` with code `INSUFFICIENT_STOCK`, message `Stock insuficiente para Latte. Disponible: 1`; nothing saved.
  - Each rejection, with nothing saved and no `takeStock`: missing `addressId` on `DELIVERY`; address not found; address of another user; unknown product; inactive product; `hasSizes` without size; size of another product; size on a product without `hasSizes`; modifier of another product; inactive modifier; same modifier twice in a line.

`OrderE2ETest` (same setup style as `addresses/AddressE2ETest`; users, category, products, size, modifier and address created in `@BeforeEach`; `@AfterEach` deletes by id in this order: `OrderItemModifier`, `OrderItem`, `Order` of the two users, `Address`, `ProductSize`, `ProductModifier`, `Product`, `Category`, `User`, using `JdbcTemplate`). Cover:
  - `POST` returns 201, message `Pedido creado exitosamente`, `data.status` `PENDING`, money strings (`"5.00"`), `data.payment` null and present, `data.user` and `data.address` absent, `data.items[0].product.name`, `.product.stock` already decremented, `.productSize.size`, `.productSize.price`, `.modifiers[0].modifier.name`.
  - `LOCAL` ignores `addressId`: `data.addressId` null, `deliveryFee` `"0.00"`; blank `notes` becomes null.
  - Validation: `{}` and a bad `deliveryType` give 400 `VALIDATION_ERROR` with `details`; `"items":[]` gives `Debe incluir al menos un producto`; `"quantity":0` gives `Cantidad debe ser mayor a 0`.
  - `DELIVERY` with the stranger's address gives 403 and stock unchanged.
  - Two lines, the second without enough stock: 400 `INSUFFICIENT_STOCK` and the first product's stock unchanged (rollback).
  - After updating the address, renaming the product and the modifier, and deleting the address and the size by SQL, `GET /orders/{id}` still shows the copied street, names and size, `address.id` null and `productSize.id` null; for a `LOCAL` order `data.address` is present and null.
  - `GET /orders`: owner sees only their own, newest first, with `user.email`; the stranger does not see them; an `ADMIN` token does.
  - `GET /orders/{id}`: stranger 403 `No tienes permiso para ver este pedido`; unknown id 404 `Pedido no encontrado`; `/orders/abc` 400 with detail `ID invalido`; no token 401.

- [ ] **Step 2: Run** `./mvnw -q test -Dtest="Order*Test"` — new tests FAIL.

- [ ] **Step 3: Implement.**

Add to `BadRequestException`:

```java
    /** For rules whose message the frontend shows as is: no field details. */
    public BadRequestException(String message) {
        super(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message);
    }
```

Add to `ProductResponse`:

```java
    public ProductResponse withName(String newName) {
        return new ProductResponse(id, newName, description, imageUrl, categoryId, productType, hasSizes,
                basePrice, stock, isActive, createdAt, updatedAt, category, sizes, modifiers);
    }
```

```java
public record CreateOrderRequest(
        @NotNull(message = "Tipo de entrega invalido")
        @Pattern(regexp = "DELIVERY|LOCAL", message = "Tipo de entrega invalido")
        String deliveryType,
        Integer addressId,
        String notes,
        @NotEmpty(message = "Debe incluir al menos un producto")
        List<@NotNull(message = "Producto invalido") @Valid Item> items) {

    public record Item(
            @NotNull(message = "Producto invalido") Integer productId,
            Integer productSizeId,
            @NotNull(message = "Cantidad debe ser mayor a 0")
            @Min(value = 1, message = "Cantidad debe ser mayor a 0")
            Integer quantity,
            List<@NotNull(message = "Modificador invalido") @Valid Modifier> modifiers) {}

    public record Modifier(@NotNull(message = "Modificador invalido") Integer modifierId) {}
}
```

```java
/**
 * One shape for the three Express variants. A null component is omitted; Optional.empty() is written as
 * JSON null (for "address" on LOCAL orders and "payment" until that module exists).
 */
public record OrderResponse(
        Integer id,
        Integer userId,
        @JsonInclude(JsonInclude.Include.NON_NULL) UserSummary user,
        Integer addressId,
        @JsonInclude(JsonInclude.Include.NON_NULL) Optional<AddressResponse> address,
        DeliveryType deliveryType,
        OrderStatus status,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal subtotal,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal deliveryFee,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal total,
        String notes,
        Instant createdAt,
        Instant updatedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<Item> items,
        @JsonInclude(JsonInclude.Include.NON_NULL) Optional<Object> payment) {

    public record UserSummary(Integer id, String name, String email) {}

    public record Item(
            Integer id,
            Integer orderId,
            Integer productId,
            Integer productSizeId,
            Integer quantity,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal unitPrice,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal totalPrice,
            ProductResponse product,
            SizeResponse productSize,
            List<Modifier> modifiers) {}

    public record Modifier(
            Integer id,
            Integer orderItemId,
            Integer modifierId,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal extraPrice,
            ModifierResponse modifier) {}
}
```

```java
/** Call inside a transaction. Names, size, extras and address come from the copies on the order. */
@Component
public class OrderMapper {

    private final ProductMapper products;

    public OrderMapper(ProductMapper products) {
        this.products = products;
    }

    public OrderResponse flat(Order o) {
        return build(o, null, null, null, null);
    }

    public OrderResponse created(Order o) {
        return build(o, null, null, items(o), Optional.empty());
    }

    public OrderResponse detailed(Order o, User user) {
        AddressResponse address = o.getDeliveryType() == DeliveryType.DELIVERY
                ? new AddressResponse(o.getAddressId(), o.getUserId(), o.getDeliveryStreet(),
                        o.getDeliveryCity(), o.getDeliveryReference(), false)
                : null;
        return build(o, new OrderResponse.UserSummary(user.getId(), user.getName(), user.getEmail()),
                Optional.ofNullable(address), items(o), Optional.empty());
    }

    private OrderResponse build(Order o, OrderResponse.UserSummary user, Optional<AddressResponse> address,
                                List<OrderResponse.Item> items, Optional<Object> payment) {
        return new OrderResponse(o.getId(), o.getUserId(), user, o.getAddressId(), address,
                o.getDeliveryType(), o.getStatus(), money(o.getSubtotal()), money(o.getDeliveryFee()),
                money(o.getTotal()), o.getNotes(), o.getCreatedAt(), o.getUpdatedAt(), items, payment);
    }

    private List<OrderResponse.Item> items(Order o) {
        return o.getItems().stream().map(i -> {
            Integer productId = i.getProduct().getId();
            SizeResponse size = i.getSize() == null ? null
                    : new SizeResponse(i.getProductSizeId(), productId, i.getSize(), money(i.getUnitPrice()));
            List<OrderResponse.Modifier> modifiers = i.getModifiers().stream()
                    .map(m -> new OrderResponse.Modifier(m.getId(), i.getId(), m.getModifierId(),
                            money(m.getExtraPrice()),
                            new ModifierResponse(m.getModifierId(), productId, m.getModifierName(),
                                    money(m.getExtraPrice()))))
                    .toList();
            return new OrderResponse.Item(i.getId(), o.getId(), productId, i.getProductSizeId(),
                    i.getQuantity(), money(i.getUnitPrice()), money(i.getTotalPrice()),
                    products.toFlatResponse(i.getProduct()).withName(i.getProductName()), size, modifiers);
        }).toList();
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
```

`OrderService`:

```java
@Service
public class OrderService {

    static final BigDecimal DELIVERY_FEE = new BigDecimal("5.00");

    // constructor injection: OrderRepository orders, ProductRepository products,
    // AddressRepository addresses, UserRepository users, OrderMapper mapper

    @Transactional(readOnly = true)
    public List<OrderResponse> list(AuthenticatedUser user) {
        List<Order> found = isCustomer(user)
                ? orders.findByUserIdOrderByCreatedAtDescIdDesc(user.id())
                : orders.findAllByOrderByCreatedAtDescIdDesc();
        Map<Integer, User> owners = users.findAllById(found.stream().map(Order::getUserId).distinct().toList())
                .stream().collect(Collectors.toMap(User::getId, Function.identity()));
        return found.stream().map(o -> mapper.detailed(o, owners.get(o.getUserId()))).toList();
    }

    @Transactional(readOnly = true)
    public OrderResponse get(Integer id, AuthenticatedUser user) {
        Order order = orders.findById(id).orElseThrow(OrderService::notFound);
        if (isCustomer(user) && !order.getUserId().equals(user.id())) {
            throw new ForbiddenException("No tienes permiso para ver este pedido");
        }
        return mapper.detailed(order, users.findById(order.getUserId()).orElseThrow());
    }

    @Transactional
    public OrderResponse create(Integer userId, CreateOrderRequest request) {
        users.lockById(userId); // same lock as address writes: the copied address cannot change under us
        Order order = new Order();
        order.setUserId(userId);
        order.setDeliveryType(DeliveryType.valueOf(request.deliveryType()));
        if (order.getDeliveryType() == DeliveryType.DELIVERY) {
            copyAddress(order, request.addressId(), userId);
        }

        List<Line> lines = request.items().stream().map(this::price).toList();
        takeStock(request.items()); // clears the persistence context: build entities only after this

        BigDecimal subtotal = BigDecimal.ZERO;
        for (Line line : lines) {
            OrderItem item = line.toEntity(products.getReferenceById(line.productId()));
            order.addItem(item);
            subtotal = subtotal.add(item.getTotalPrice());
        }
        order.setSubtotal(subtotal);
        order.setDeliveryFee(order.getDeliveryType() == DeliveryType.DELIVERY ? DELIVERY_FEE : BigDecimal.ZERO);
        order.setTotal(subtotal.add(order.getDeliveryFee()));
        order.setNotes(request.notes() == null || request.notes().isBlank() ? null : request.notes());
        return mapper.created(orders.save(order));
    }
```

Private members to write:

- `copyAddress`: `addressId == null` → `new BadRequestException("Direccion requerida para delivery")`; `addresses.findById` empty → `NotFoundException("Direccion no encontrada")`; `userId` differs → `ForbiddenException("No tienes permiso para usar esta direccion")`; set `addressId`, `deliveryStreet`, `deliveryCity`, `deliveryReference`.
- `record Line(Integer productId, Integer productSizeId, String productName, Size size, int quantity, BigDecimal unitPrice, BigDecimal totalPrice, List<ProductModifier> modifiers)` with `OrderItem toEntity(Product reference)` that copies every value and adds `new OrderItemModifier(m.getId(), m.getName(), m.getExtraPrice())` per modifier. Reading the getters of the detached modifiers is safe: they are basic columns already loaded.
- `price(Item)`:
  - `products.findById(productId).filter(Product::getIsActive)` or `NotFoundException("Producto con id " + id + " no encontrado")`.
  - `hasSizes` and no `productSizeId` → `BadRequestException("Debe seleccionar un tamaño para " + name)`.
  - `productSizeId` present: find it in `product.getSizes()`; missing, or product without `hasSizes` → `BadRequestException("Tamaño invalido para " + name)`. `unitPrice` = size price, else `basePrice`.
  - For each requested modifier (null list = none): must exist in `product.getModifiers()`, be active, and not repeat (use a `Set<Integer>`) → `BadRequestException("Modificador invalido para " + name)`.
  - `totalPrice` = (`unitPrice` + sum of extras) × quantity.
- `takeStock(List<Item>)`:

```java
        Map<Integer, Integer> quantities = new TreeMap<>(); // ascending ids: concurrent orders cannot deadlock
        for (var item : items) {
            // saturate: an int overflow would turn the decrement into an increment
            quantities.merge(item.productId(), item.quantity(),
                    (a, b) -> (int) Math.min((long) a + b, Integer.MAX_VALUE));
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        quantities.forEach((id, quantity) -> {
            if (products.takeStock(id, quantity, now) == 0) {
                Product p = products.findById(id).filter(Product::getIsActive)
                        .orElseThrow(() -> productNotFound(id));
                throw new AppException(HttpStatus.BAD_REQUEST, "INSUFFICIENT_STOCK",
                        "Stock insuficiente para " + p.getName() + ". Disponible: " + p.getStock());
            }
        });
```

- `isCustomer(user)` = `"CUSTOMER".equals(user.role())`; `static NotFoundException notFound()` = `new NotFoundException("Pedido no encontrado")`.

`OrderController` (`@RequestMapping("/orders")`), modelled on `AddressController`, including its local `MethodArgumentTypeMismatchException` handler with detail `ID invalido`:

- `@GetMapping` → `ApiResponse.ok(service.list(user))`
- `@GetMapping("/{id}")` → `ApiResponse.ok(service.get(id, user))`
- `@PostMapping @ResponseStatus(HttpStatus.CREATED)` with `@Valid @RequestBody` → `ApiResponse.ok(service.create(user.id(), request), "Pedido creado exitosamente")`

- [ ] **Step 4: Run** `./mvnw -q test -Dtest="Order*Test"` — PASS. Then `./mvnw -q test` — PASS.
- [ ] **Step 5: Commit** `feat(orders): create and read orders`

---

### Task 3: Status changes and concurrency

**Files:**
- Create: `orders/dto/UpdateOrderStatusRequest.java`, `orders/OrderConcurrencyE2ETest.java` (test)
- Modify: `orders/service/OrderService.java`, `orders/controller/OrderController.java`, `shared/security/SecurityConfig.java`
- Test: add to `orders/OrderServiceTest.java`, `orders/OrderE2ETest.java`

- [ ] **Step 1: Write the failing tests.**

Unit (`OrderServiceTest`): parameterized table of transitions. Allowed: `PENDING→PAID`, `PENDING→CANCELLED`, `PAID→PREPARING`, `PAID→DELIVERED`, `PREPARING→READY`, `READY→DELIVERED`. Rejected with exact message:

| From → to | Message |
|---|---|
| `PAID→PAID`, `PAID→PENDING`, `READY→PREPARING` | `No se puede retroceder a un estado anterior` |
| `PENDING→PREPARING`, `PENDING→DELIVERED` | `El pedido debe estar pagado antes de avanzar` |
| `PAID→CANCELLED`, `DELIVERED→CANCELLED` | `Solo se puede cancelar un pedido pendiente` |
| `CANCELLED→PAID`, `CANCELLED→CANCELLED` | `El pedido está cancelado` |

Plus: cancelling an order with two lines of the same product calls `returnStock` once with the sum; unknown id → `Pedido no encontrado`.

E2E: `PATCH` by admin returns 200, message `Estado del pedido actualizado`, the flat shape (`items`, `payment`, `user`, `address` absent); cancelling restores stock; a `CUSTOMER` gets 403 even with body `{}`; bad value gives 400 with detail `Estado invalido`; unknown id 404.

Concurrency (`OrderConcurrencyE2ETest`, style of `AddressConcurrencyE2ETest`: `CyclicBarrier`, 4 threads, 5 rounds, timeouts):
- `theLastUnitsAreSoldOnce`: each round set stock to 1; 4 users post a `LOCAL` order of 1 → statuses contain exactly one 201 and three 400; stock is 0. Use different users, so the user-row lock does not serialize them and only the conditional update protects.
- `simultaneousCancellationsReturnTheStockOnce`: each round create an order of 2 from stock 2; 4 admin `PATCH CANCELLED` → exactly one 200, three 400; stock is 2.

- [ ] **Step 2: Run** `./mvnw -q test -Dtest="Order*Test"` — new tests FAIL.

- [ ] **Step 3: Implement.**

```java
public record UpdateOrderStatusRequest(
        @NotNull(message = "Estado invalido")
        @Pattern(regexp = "PENDING|PAID|PREPARING|READY|DELIVERED|CANCELLED", message = "Estado invalido")
        String status) {}
```

```java
    @Transactional
    public OrderResponse updateStatus(Integer id, OrderStatus next) {
        Order order = orders.findForUpdateById(id).orElseThrow(OrderService::notFound);
        checkTransition(order.getStatus(), next);
        order.setStatus(next);
        if (next == OrderStatus.CANCELLED) {
            returnStock(order);
        }
        orders.flush(); // fire @PreUpdate so the response carries the fresh updatedAt
        return mapper.flat(order);
    }

    private static void checkTransition(OrderStatus current, OrderStatus next) {
        String error = null;
        if (current == OrderStatus.CANCELLED) error = "El pedido está cancelado";
        else if (next == OrderStatus.CANCELLED) {
            if (current != OrderStatus.PENDING) error = "Solo se puede cancelar un pedido pendiente";
        } else if (next.ordinal() <= current.ordinal()) error = "No se puede retroceder a un estado anterior";
        else if (current == OrderStatus.PENDING && next != OrderStatus.PAID) {
            error = "El pedido debe estar pagado antes de avanzar";
        }
        if (error != null) throw new BadRequestException(error);
    }

    private void returnStock(Order order) {
        Map<Integer, Integer> quantities = new TreeMap<>();
        for (OrderItem item : order.getItems()) {
            quantities.merge(item.getProduct().getId(), item.getQuantity(), Integer::sum);
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        quantities.forEach((productId, quantity) -> products.returnStock(productId, quantity, now));
    }
```

Controller:

```java
    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<OrderResponse> updateStatus(@PathVariable Integer id,
                                                   @Valid @RequestBody UpdateOrderStatusRequest request) {
        return ApiResponse.ok(service.updateStatus(id, OrderStatus.valueOf(request.status())),
                "Estado del pedido actualizado");
    }
```

`SecurityConfig`, next to the catalog write rules:

```java
                .requestMatchers(HttpMethod.PATCH, "/orders/**").hasRole("ADMIN")
```

- [ ] **Step 4: Run** `./mvnw -q test` — all PASS.
- [ ] **Step 5: Commit** `feat(orders): change order status and return stock on cancel`

---

### Task 4: Catalog test cleanup, version and documentation

**Files:**
- Modify: `catalog/CategoryConcurrencyE2ETest.java`, `catalog/ProductConcurrencyE2ETest.java`, `app/backend/pom.xml`, `shared/config/OpenApiConfig.java`, `README.md`, `docs/pendientes.md`, `docs/cambios-frontend.md`, the spec

- [ ] **Step 1:** Replace `deleteAll()` in both catalog concurrency tests: delete only the rows each test created (the product and category by entity; the `carrera-N` categories via `findBySlug`). Replace `assertThat(categories.count()).isEqualTo(ROUNDS)` with nothing: the per-round `findBySlug` assertion already covers it. Run both classes — PASS.
- [ ] **Step 2:** Version `3.0.0-alpha.4` in `pom.xml` and `OpenApiConfig.java`.
- [ ] **Step 3:** `README.md`: add the four order endpoints, the status transitions, mark stage `orders` as done, following the README's current format.
- [ ] **Step 4:** `docs/pendientes.md` (follow its own maintenance rules, verify each claim in code):
  - move to "Resueltos", with the commit, every item under "Para la etapa `orders`" that is done, and the catalog `deleteAll` item;
  - keep open: pagination of `GET /orders` (needs a contract change); expiry of `PENDING` orders (move to `payments`);
  - add under `payments`: a rejected payment must not return stock; approving a payment must lock the order row (`findForUpdateById`) and only move from `PENDING`, so a cancelled order is never marked paid; until then each checkout retry creates a new order and reserves stock;
  - add under quality: `POST /orders` has no `Idempotency-Key` (the frontend would have to send it); a decimal such as `"quantity": 1.5` is truncated to 1 by Jackson in every module; no cap on the number of lines per order;
  - add to accepted contract differences: new transition rules and messages, `CANCELLED`, required size, repeated modifier rejected, `address.isDefault` always `false` in orders.
- [ ] **Step 5:** `docs/cambios-frontend.md`: update "Última revisión" and drop the "dependen de que `orders` esté implementado" condition. In the spec set **Estado** to `Aprobado e implementado`, and note under the validation table that a value of the wrong JSON type answers 400 `BAD_REQUEST` "Cuerpo de la petición inválido", as in the other modules.
- [ ] **Step 6:** `./mvnw -q test` — all PASS.
- [ ] **Step 7: Commit** `chore: bump backend version to 3.0.0-alpha.4` (pom + OpenApiConfig), `test(catalog): delete only the rows each test creates`, `docs: document the orders module`
