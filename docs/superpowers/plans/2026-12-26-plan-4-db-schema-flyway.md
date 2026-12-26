# Esquema propio con Flyway — Plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Que Spring Boot cree y sea dueño del esquema con Flyway, con las mejoras de la auditoría.

**Architecture:** `V1__schema.sql` define el esquema completo sobre una base vacía; `V2__sample_catalog.sql` vive en `db/seed` y los tests no la cargan. Hibernate sigue en `validate`. Las reglas nuevas que el cliente puede incumplir se validan en DTO o service antes de llegar a la base.

**Tech Stack:** Java 21, Spring Boot 4.2.1, Flyway (`spring-boot-starter-flyway`), PostgreSQL 16, Testcontainers, JUnit 5, Mockito, MockMvc.

**Spec:** `docs/superpowers/specs/2026-12-26-db-schema-flyway-design.md`

## Global Constraints

- Rama `feat/db-schema`. Sin push ni merge.
- Commits Conventional Commits, **sin** `Co-Authored-By` ni líneas de atribución.
- No modificar `app/legacy-backend-express` ni `app/frontend`.
- No conectarse a Neon ni borrar bases: solo Testcontainers o un PostgreSQL desechable.
- Claves primarias enteras; mismos nombres de campos JSON y mismos valores que hoy.
- `ddl-auto=validate`; `baseline-on-migrate` desactivado.
- Versión `2.0.0-alpha.2.1` en `pom.xml` y `OpenApiConfig.java`.
- No crear entidades de `Address`, `Order` ni `Payment`.
- Package base `com.alfredontdev.coffeevibes`. Seguir la skill `spring-boot-pro`.
- Comandos desde `app/backend` en Git Bash, con `export JAVA_HOME="/c/Users/Alfredo/.jdks/corretto-21.0.12"`. Docker corriendo.

Abreviaturas de rutas: `MAIN` = `app/backend/src/main/java/com/alfredontdev/coffeevibes`, `TEST` = `app/backend/src/test/java/com/alfredontdev/coffeevibes`, `RES` = `app/backend/src/main/resources`, `TRES` = `app/backend/src/test/resources`.

---

### Task 1: Flyway, V1 y fechas como `Instant`

Van juntas: con `ddl-auto=validate` el esquema nuevo y las entidades deben cambiar a la vez.

**Files:**
- Create: `RES/db/migration/V1__schema.sql`, `TRES/config/application.yml`, `TEST/shared/support/SchemaTest.java`
- Modify: `app/backend/pom.xml`, `MAIN/shared/config/OpenApiConfig.java`, `RES/application.yml`, `TEST/shared/support/PostgresTestContainerConfig.java`, `MAIN/users/entity/User.java`, `MAIN/catalog/entity/Product.java`, `MAIN/catalog/entity/Category.java`, `MAIN/catalog/mapper/ProductMapper.java`, `MAIN/users/service/UserService.java`, `MAIN/auth/service/AuthService.java`, `TEST/users/UserServiceTest.java`
- Delete: `TEST/shared/support/PrismaSchemaTest.java`

**Interfaces:**
- Produces: esquema V1; `User.getCreatedAt()/getUpdatedAt()`, `Product.getCreatedAt()/getUpdatedAt()`, `Category.getCreatedAt()` devuelven `java.time.Instant`.

- [ ] **Step 1: Escribir `SchemaTest` (falla contra el esquema de Prisma)**

```java
package com.alfredontdev.coffeevibes.shared.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** One failing statement per test: PostgreSQL aborts the transaction after the first violation. */
@SpringBootTest
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
@Transactional
class SchemaTest {

    @Autowired JdbcTemplate jdbc;

    int user;
    int otherUser;
    int address;
    int category;
    int product;

    @BeforeEach
    void seed() {
        user = id("""
                insert into "User" ("email") values ('schema@x.com') returning "id"
                """);
        otherUser = id("""
                insert into "User" ("email") values ('other-schema@x.com') returning "id"
                """);
        address = id("""
                insert into "Address" ("userId", "street", "city", "isDefault")
                values (%d, 'Calle 1', 'Lima', true) returning "id"
                """.formatted(user));
        category = id("""
                insert into "Category" ("name", "slug") values ('Schema', 'schema') returning "id"
                """);
        product = id("""
                insert into "Product" ("name", "categoryId", "productType", "basePrice")
                values ('P', %d, 'grano', 1) returning "id"
                """.formatted(category));
    }

    private int id(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    private void rejected(String sql) {
        assertThatThrownBy(() -> jdbc.update(sql)).isInstanceOf(DataIntegrityViolationException.class);
    }

    private String fill(String sql) {
        return sql.replace("{user}", "" + user).replace("{other}", "" + otherUser)
                .replace("{address}", "" + address).replace("{category}", "" + category)
                .replace("{product}", "" + product);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "insert into \"User\" (\"email\") values ('SCHEMA@x.com')",
        "insert into \"User\" (\"email\") values ('   ')",
        "insert into \"Address\" (\"userId\", \"street\", \"city\", \"isDefault\") values ({user}, 's', 'c', true)",
        "insert into \"Address\" (\"userId\", \"street\", \"city\") values ({user}, '', 'c')",
        "insert into \"Address\" (\"userId\", \"street\", \"city\") values ({user}, 's', ' ')",
        "insert into \"Category\" (\"name\", \"slug\") values ('X', '')",
        "insert into \"Product\" (\"name\", \"categoryId\", \"productType\", \"basePrice\") values ('N', {category}, 'otro', 1)",
        "update \"Product\" set \"stock\" = -1 where \"id\" = {product}",
        "update \"Product\" set \"basePrice\" = -1 where \"id\" = {product}",
        "update \"Product\" set \"name\" = ' ' where \"id\" = {product}",
        "insert into \"ProductSize\" (\"productId\", \"size\", \"price\") values ({product}, 'SMALL', -1)",
        "insert into \"ProductModifier\" (\"productId\", \"name\", \"extraPrice\") values ({product}, 'm', -1)",
        "insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"deliveryFee\", \"total\") values ({user}, 'LOCAL', 1, 0, 2)",
        "insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"deliveryFee\", \"total\") values ({user}, 'LOCAL', -1, 0, -1)",
        "insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"total\") values ({user}, 'DELIVERY', 1, 1)",
        "insert into \"Order\" (\"userId\", \"addressId\", \"deliveryType\", \"subtotal\", \"total\") values ({user}, {address}, 'LOCAL', 1, 1)",
        "insert into \"Order\" (\"userId\", \"addressId\", \"deliveryType\", \"deliveryStreet\", \"deliveryCity\", \"subtotal\", \"total\") values ({other}, {address}, 'DELIVERY', 's', 'c', 1, 1)"
    })
    void rejectsInvalidRows(String sql) {
        rejected(fill(sql));
    }

    @Test
    void rejectsZeroQuantityAndSizeWithoutItsCopy() {
        int order = localOrder();

        rejected("""
                insert into "OrderItem" ("orderId", "productId", "productName", "quantity", "unitPrice", "totalPrice")
                values (%d, %d, 'P', 0, 1, 0)
                """.formatted(order, product));
    }

    @Test
    void rejectsAProductSizeWithoutTheSizeCopy() {
        int size = id("""
                insert into "ProductSize" ("productId", "size", "price") values (%d, 'SMALL', 1) returning "id"
                """.formatted(product));

        rejected("""
                insert into "OrderItem"
                    ("orderId", "productId", "productSizeId", "productName", "quantity", "unitPrice", "totalPrice")
                values (%d, %d, %d, 'P', 1, 1, 1)
                """.formatted(localOrder(), product, size));
    }

    @Test
    void rejectsARepeatedModifierNamePerProduct() {
        String sql = "insert into \"ProductModifier\" (\"productId\", \"name\") values (" + product + ", 'm')";
        jdbc.update(sql);

        rejected(sql);
    }

    @Test
    void allowsSeveralPaymentsPerOrderButNotARepeatedMercadoPagoId() {
        int order = localOrder();
        String sql = "insert into \"Payment\" (\"orderId\", \"mpPaymentId\", \"amount\") values (" + order + ", '%s', 1)";
        jdbc.update(sql.formatted("mp-1"));
        jdbc.update(sql.formatted("mp-2"));

        rejected(sql.formatted("mp-1"));
    }

    @Test
    void deletingAnAddressKeepsTheCopyOnTheOrder() {
        int order = id("""
                insert into "Order" ("userId", "addressId", "deliveryType", "deliveryStreet", "deliveryCity",
                                     "subtotal", "total")
                values (%d, %d, 'DELIVERY', 'Calle 1', 'Lima', 1, 1) returning "id"
                """.formatted(user, address));

        jdbc.update("delete from \"Address\" where \"id\" = " + address);

        Map<String, Object> row = jdbc.queryForMap("select * from \"Order\" where \"id\" = " + order);
        assertThat(row.get("addressId")).isNull();
        assertThat(row.get("userId")).isEqualTo(user);
        assertThat(row.get("deliveryStreet")).isEqualTo("Calle 1");
    }

    @Test
    void referenceDataAndEnumsAreInPlace() {
        assertThat(jdbc.queryForList("select \"code\" from \"ProductType\" order by \"code\"", String.class))
                .containsExactly("accesorio", "bebida", "grano", "molido");
        assertThat(jdbc.queryForObject("""
                select string_agg(e.enumlabel, ',' order by e.enumsortorder)
                from pg_enum e join pg_type t on t.oid = e.enumtypid where t.typname = 'OrderStatus'
                """, String.class)).isEqualTo("PENDING,PAID,PREPARING,READY,DELIVERED,CANCELLED");
    }

    @Test
    void noTimestampColumnLacksTimeZone() {
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_schema = 'public' and data_type = 'timestamp without time zone'
                  and table_name <> 'flyway_schema_history'
                """, Integer.class)).isZero();
    }

    private int localOrder() {
        return id("""
                insert into "Order" ("userId", "deliveryType", "subtotal", "total")
                values (%d, 'LOCAL', 1, 1) returning "id"
                """.formatted(user));
    }
}
```

Borrar `PrismaSchemaTest.java`.

- [ ] **Step 2: Correr y ver el fallo**

Run: `./mvnw -q test -Dtest=SchemaTest`
Expected: FAIL (no existe `ProductType`, `column ... does not exist`).

- [ ] **Step 3: Dependencias y versión en `pom.xml`**

Cambiar `<version>2.0.0-alpha.2</version>` por `<version>2.0.0-alpha.2.1</version>` y agregar:

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-flyway</artifactId>
</dependency>
<dependency>
    <groupId>org.flywaydb</groupId>
    <artifactId>flyway-database-postgresql</artifactId>
</dependency>
```

En `OpenApiConfig.java`: `.version("2.0.0-alpha.2.1")`. Si algún test afirma la versión anterior, actualizarlo.

- [ ] **Step 4: Configurar Flyway**

`RES/application.yml`, dentro de `spring:`:

```yaml
  flyway:
    locations: classpath:db/migration,classpath:db/seed
```

`TRES/config/application.yml` (se combina con el principal y tiene prioridad):

```yaml
# Tests expect an empty catalog, so sample data (db/seed) is not loaded.
spring:
  flyway:
    locations: classpath:db/migration
```

- [ ] **Step 5: Escribir `RES/db/migration/V1__schema.sql`**

```sql
CREATE TYPE "Role" AS ENUM ('CUSTOMER', 'ADMIN');
CREATE TYPE "Size" AS ENUM ('SMALL', 'MEDIUM', 'LARGE');
CREATE TYPE "DeliveryType" AS ENUM ('DELIVERY', 'LOCAL');
CREATE TYPE "OrderStatus" AS ENUM ('PENDING', 'PAID', 'PREPARING', 'READY', 'DELIVERED', 'CANCELLED');
CREATE TYPE "PaymentStatus" AS ENUM ('PENDING', 'APPROVED', 'REJECTED', 'REFUNDED');

CREATE TABLE "User" (
    "id"        SERIAL PRIMARY KEY,
    "email"     TEXT NOT NULL CONSTRAINT "User_email_check" CHECK ("email" ~ '\S'),
    "name"      TEXT,
    "password"  TEXT,
    "role"      "Role" NOT NULL DEFAULT 'CUSTOMER',
    "googleId"  TEXT CONSTRAINT "User_googleId_key" UNIQUE,
    "phone"     TEXT,
    "createdAt" TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    "updatedAt" TIMESTAMPTZ(3) NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX "User_email_lower_key" ON "User" (lower("email"));

CREATE TABLE "Address" (
    "id"        SERIAL PRIMARY KEY,
    "userId"    INTEGER NOT NULL REFERENCES "User" ("id"),
    "street"    TEXT NOT NULL CONSTRAINT "Address_street_check" CHECK ("street" ~ '\S'),
    "city"      TEXT NOT NULL CONSTRAINT "Address_city_check" CHECK ("city" ~ '\S'),
    "reference" TEXT,
    "isDefault" BOOLEAN NOT NULL DEFAULT false,
    "createdAt" TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    -- target of the composite foreign key on "Order"
    CONSTRAINT "Address_id_userId_key" UNIQUE ("id", "userId")
);
CREATE INDEX "Address_userId_idx" ON "Address" ("userId");
CREATE UNIQUE INDEX "Address_one_default_per_user_key" ON "Address" ("userId") WHERE "isDefault";

CREATE TABLE "Category" (
    "id"        SERIAL PRIMARY KEY,
    "name"      TEXT NOT NULL CONSTRAINT "Category_name_key" UNIQUE
                CONSTRAINT "Category_name_check" CHECK ("name" ~ '\S'),
    "slug"      TEXT NOT NULL CONSTRAINT "Category_slug_key" UNIQUE
                CONSTRAINT "Category_slug_check" CHECK ("slug" ~ '\S'),
    "createdAt" TIMESTAMPTZ(3) NOT NULL DEFAULT now()
);

CREATE TABLE "ProductType" (
    "code" TEXT PRIMARY KEY
);
INSERT INTO "ProductType" ("code") VALUES ('grano'), ('molido'), ('bebida'), ('accesorio');

CREATE TABLE "Product" (
    "id"          SERIAL PRIMARY KEY,
    "name"        TEXT NOT NULL CONSTRAINT "Product_name_check" CHECK ("name" ~ '\S'),
    "description" TEXT,
    "imageUrl"    TEXT,
    "categoryId"  INTEGER NOT NULL REFERENCES "Category" ("id"),
    "productType" TEXT NOT NULL REFERENCES "ProductType" ("code"),
    "hasSizes"    BOOLEAN NOT NULL DEFAULT false,
    "basePrice"   DECIMAL(10,2) NOT NULL CONSTRAINT "Product_basePrice_check" CHECK ("basePrice" >= 0),
    "stock"       INTEGER NOT NULL DEFAULT 0 CONSTRAINT "Product_stock_check" CHECK ("stock" >= 0),
    "isActive"    BOOLEAN NOT NULL DEFAULT true,
    "createdAt"   TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    "updatedAt"   TIMESTAMPTZ(3) NOT NULL DEFAULT now()
);
CREATE INDEX "Product_categoryId_idx" ON "Product" ("categoryId");
CREATE INDEX "Product_productType_idx" ON "Product" ("productType");

CREATE TABLE "ProductSize" (
    "id"        SERIAL PRIMARY KEY,
    "productId" INTEGER NOT NULL REFERENCES "Product" ("id"),
    "size"      "Size" NOT NULL,
    "price"     DECIMAL(10,2) NOT NULL CONSTRAINT "ProductSize_price_check" CHECK ("price" >= 0),
    "createdAt" TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    CONSTRAINT "ProductSize_productId_size_key" UNIQUE ("productId", "size")
);

CREATE TABLE "ProductModifier" (
    "id"         SERIAL PRIMARY KEY,
    "productId"  INTEGER NOT NULL REFERENCES "Product" ("id"),
    "name"       TEXT NOT NULL CONSTRAINT "ProductModifier_name_check" CHECK ("name" ~ '\S'),
    "extraPrice" DECIMAL(10,2) NOT NULL DEFAULT 0
                 CONSTRAINT "ProductModifier_extraPrice_check" CHECK ("extraPrice" >= 0),
    "isActive"   BOOLEAN NOT NULL DEFAULT true,
    "createdAt"  TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    CONSTRAINT "ProductModifier_productId_name_key" UNIQUE ("productId", "name")
);

CREATE TABLE "Order" (
    "id"                SERIAL PRIMARY KEY,
    "userId"            INTEGER NOT NULL REFERENCES "User" ("id"),
    "addressId"         INTEGER,
    "deliveryType"      "DeliveryType" NOT NULL,
    "deliveryStreet"    TEXT,
    "deliveryCity"      TEXT,
    "deliveryReference" TEXT,
    "status"            "OrderStatus" NOT NULL DEFAULT 'PENDING',
    "subtotal"          DECIMAL(10,2) NOT NULL CONSTRAINT "Order_subtotal_check" CHECK ("subtotal" >= 0),
    "deliveryFee"       DECIMAL(10,2) NOT NULL DEFAULT 0
                        CONSTRAINT "Order_deliveryFee_check" CHECK ("deliveryFee" >= 0),
    "total"             DECIMAL(10,2) NOT NULL,
    "notes"             TEXT,
    "createdAt"         TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    "updatedAt"         TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    CONSTRAINT "Order_total_check" CHECK ("total" = "subtotal" + "deliveryFee"),
    CONSTRAINT "Order_delivery_address_check" CHECK (
        ("deliveryType" = 'DELIVERY'
            AND "deliveryStreet" IS NOT NULL AND "deliveryStreet" ~ '\S'
            AND "deliveryCity" IS NOT NULL AND "deliveryCity" ~ '\S')
        OR ("deliveryType" = 'LOCAL'
            AND "addressId" IS NULL AND "deliveryStreet" IS NULL
            AND "deliveryCity" IS NULL AND "deliveryReference" IS NULL)),
    -- the address must belong to the buyer; only "addressId" is cleared when it is deleted
    CONSTRAINT "Order_address_owner_fkey" FOREIGN KEY ("addressId", "userId")
        REFERENCES "Address" ("id", "userId") ON DELETE SET NULL ("addressId")
);
CREATE INDEX "Order_userId_idx" ON "Order" ("userId");
CREATE INDEX "Order_addressId_idx" ON "Order" ("addressId");

CREATE TABLE "OrderItem" (
    "id"            SERIAL PRIMARY KEY,
    "orderId"       INTEGER NOT NULL REFERENCES "Order" ("id"),
    "productId"     INTEGER NOT NULL REFERENCES "Product" ("id"),
    "productSizeId" INTEGER REFERENCES "ProductSize" ("id") ON DELETE SET NULL,
    "productName"   TEXT NOT NULL CONSTRAINT "OrderItem_productName_check" CHECK ("productName" ~ '\S'),
    "size"          "Size",
    "quantity"      INTEGER NOT NULL CONSTRAINT "OrderItem_quantity_check" CHECK ("quantity" > 0),
    "unitPrice"     DECIMAL(10,2) NOT NULL CONSTRAINT "OrderItem_unitPrice_check" CHECK ("unitPrice" >= 0),
    "totalPrice"    DECIMAL(10,2) NOT NULL CONSTRAINT "OrderItem_totalPrice_check" CHECK ("totalPrice" >= 0),
    "createdAt"     TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    CONSTRAINT "OrderItem_size_copy_check" CHECK ("productSizeId" IS NULL OR "size" IS NOT NULL)
);
CREATE INDEX "OrderItem_orderId_idx" ON "OrderItem" ("orderId");
CREATE INDEX "OrderItem_productId_idx" ON "OrderItem" ("productId");
CREATE INDEX "OrderItem_productSizeId_idx" ON "OrderItem" ("productSizeId");

CREATE TABLE "OrderItemModifier" (
    "id"           SERIAL PRIMARY KEY,
    "orderItemId"  INTEGER NOT NULL REFERENCES "OrderItem" ("id"),
    "modifierId"   INTEGER NOT NULL REFERENCES "ProductModifier" ("id"),
    "modifierName" TEXT NOT NULL CONSTRAINT "OrderItemModifier_modifierName_check" CHECK ("modifierName" ~ '\S'),
    "extraPrice"   DECIMAL(10,2) NOT NULL CONSTRAINT "OrderItemModifier_extraPrice_check" CHECK ("extraPrice" >= 0),
    "createdAt"    TIMESTAMPTZ(3) NOT NULL DEFAULT now()
);
CREATE INDEX "OrderItemModifier_orderItemId_idx" ON "OrderItemModifier" ("orderItemId");
CREATE INDEX "OrderItemModifier_modifierId_idx" ON "OrderItemModifier" ("modifierId");

CREATE TABLE "Payment" (
    "id"             SERIAL PRIMARY KEY,
    "orderId"        INTEGER NOT NULL REFERENCES "Order" ("id"),
    "mpPaymentId"    TEXT CONSTRAINT "Payment_mpPaymentId_key" UNIQUE,
    "mpPreferenceId" TEXT,
    "status"         "PaymentStatus" NOT NULL DEFAULT 'PENDING',
    "amount"         DECIMAL(10,2) NOT NULL CONSTRAINT "Payment_amount_check" CHECK ("amount" >= 0),
    "createdAt"      TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    "updatedAt"      TIMESTAMPTZ(3) NOT NULL DEFAULT now()
);
CREATE INDEX "Payment_orderId_idx" ON "Payment" ("orderId");
```

- [ ] **Step 6: Contenedor de tests vacío**

`PostgresTestContainerConfig` queda así:

```java
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestContainerConfig {

    /** Empty database: Flyway builds the schema, as in production. */
    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:16-alpine");
    }
}
```

- [ ] **Step 7: Entidades y consumidores a `Instant`**

`User.java` y `Product.java`: los campos pasan a `private Instant createdAt;` / `private Instant updatedAt;` y los callbacks a:

```java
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
```

Quitar el comentario sobre Prisma y los imports de `LocalDateTime` y `ZoneOffset`.

`Category.java` agrega:

```java
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
```

`ProductMapper`: pasar `p.getCreatedAt(), p.getUpdatedAt()` directamente y borrar el método `instant`. `UserService` y `AuthService`: quitar `.toInstant(ZoneOffset.UTC)`. `UserServiceTest`: `u.setCreatedAt(Instant.parse("2026-01-01T10:00:00Z"));` y `u.setUpdatedAt(Instant.parse("2026-01-02T10:00:00Z"));`.

- [ ] **Step 8: Toda la suite**

Run: `./mvnw -q test`
Expected: PASS. Si un `@DataJpaTest` falla en `validate` por tablas inexistentes, la slice no cargó Flyway: agregar `@ImportAutoConfiguration(org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration.class)` a esa clase.

- [ ] **Step 9: Commit**

```bash
git add -A app/backend
git commit -m "feat(db): manage the schema with Flyway and harden it"
```

---

### Task 2: Email sin distinguir mayúsculas

**Files:**
- Modify: `MAIN/users/repository/UserRepository.java`, `TEST/users/UserRepositoryTest.java`, `TEST/auth/AuthE2ETest.java`

**Interfaces:**
- Produces: `Optional<User> findByEmail(String email)` insensible a mayúsculas (misma firma).

- [ ] **Step 1: Tests en rojo**

En `UserRepositoryTest.mapsUserWithNativeRoleEnumAndTimestamps`, reemplazar la última línea por:

```java
        assertThat(users.findByEmail("ADMIN@x.com")).map(User::getEmail).contains("admin@x.com");
```

En `AuthE2ETest`:

```java
    @Test
    void registerWithTheSameEmailInAnotherCaseIs409() throws Exception {
        users.saveAndFlush(new User("ana@x.com", "Ana", "h"));

        postJson("/auth/register", "{\"email\":\"Ana@X.com\",\"name\":\"Ana\",\"password\":\"secret1\"}")
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.message").value("El email ya está registrado"));
    }

    @Test
    void loginIgnoresEmailCaseAndReturnsTheStoredEmail() throws Exception {
        users.saveAndFlush(new User("Admin@x.com", "Admin", NODE_ADMIN123));

        postJson("/auth/login", "{\"email\":\"admin@X.com\",\"password\":\"admin123\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.user.email").value("Admin@x.com"));
    }
```

- [ ] **Step 2: Ver el fallo**

Run: `./mvnw -q test -Dtest='UserRepositoryTest,AuthE2ETest'`
Expected: FAIL en la búsqueda y en el login (401). El de 409 puede pasar ya por el índice.

- [ ] **Step 3: Implementar**

En `UserRepository` (import `org.springframework.data.repository.query.Param`):

```java
    /** lower() on both sides matches the unique index; findByEmailIgnoreCase would use upper() and skip it. */
    @Query("select u from User u where lower(u.email) = lower(:email)")
    Optional<User> findByEmail(@Param("email") String email);
```

- [ ] **Step 4: Verde**

Run: `./mvnw -q test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -A app/backend
git commit -m "fix(users): look up emails ignoring case"
```

---

### Task 3: 400 antes de chocar con las restricciones

**Files:**
- Create: `MAIN/shared/error/BadRequestException.java`
- Modify: `MAIN/catalog/repository/ProductRepository.java`, `MAIN/catalog/service/ProductService.java`, `MAIN/catalog/service/CategoryService.java`, `MAIN/catalog/dto/CreateProductRequest.java`, `MAIN/catalog/dto/UpdateProductRequest.java`
- Test: `TEST/catalog/ProductWriteE2ETest.java`, `TEST/catalog/CategoryE2ETest.java`, `TEST/catalog/ProductServiceTest.java`, `TEST/catalog/CategoryServiceTest.java`

**Interfaces:**
- Produces: `new BadRequestException(String field, String message)` (400 `VALIDATION_ERROR`, "Datos inválidos", un detalle); `boolean ProductRepository.productTypeExists(String code)`.

- [ ] **Step 1: Tests en rojo**

Unitarios. En `CategoryServiceTest`:

```java
    @Test
    void createRejectsANameWithoutLettersOrDigits() {
        assertThatThrownBy(() -> service.create("!!!"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(categories, never()).saveAndFlush(any());
    }
```

En `ProductServiceTest`:

```java
    @Test
    void createRejectsAnUnknownProductType() {
        CreateProductRequest request = new CreateProductRequest(
                "Latte", null, null, 1, "otro", false, new BigDecimal("4.50"), 0);

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.details()).extracting(d -> d.field()).containsExactly("productType"));
        verify(products, never()).save(any());
    }
```

E2E, siguiendo los helpers de autenticación y peticiones que ya tiene cada clase (token `ADMIN`, categoría creada en el propio test):

- `POST /products` con `"productType":"otro"` → 400, `$.error.code` `VALIDATION_ERROR`, `$.error.details[0].field` `productType`, mensaje `Tipo de producto inválido`.
- `PUT /products/{id}` con `{"productType":"otro"}` → igual, y el producto conserva su tipo.
- `POST /products` con `"basePrice":-1` → 400, detalle `basePrice`, mensaje `Precio base no puede ser negativo`.
- `PUT /products/{id}` con `{"basePrice":-1}` → igual.
- `POST /categories` con `{"name":"!!!"}` → 400, detalle `name`, mensaje `Nombre inválido`.
- `PUT /categories/{id}` con `{"name":"!!!"}` → igual.

- [ ] **Step 2: Ver el fallo**

Run: `./mvnw -q test -Dtest='Product*Test,Category*Test'`
Expected: FAIL (hoy responden 409 o 201).

- [ ] **Step 3: Implementar**

`BadRequestException.java`:

```java
package com.alfredontdev.coffeevibes.shared.error;

import java.util.List;
import org.springframework.http.HttpStatus;

/** A rule only the service can check, reported with the same shape as bean validation. */
public class BadRequestException extends AppException {
    public BadRequestException(String field, String message) {
        super(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Datos inválidos",
                List.of(new ErrorResponse.Detail(field, message)));
    }
}
```

`ProductRepository`:

```java
    /** "ProductType" is reference data with no entity of its own. */
    @Query(nativeQuery = true, value = "select exists(select 1 from \"ProductType\" where \"code\" = :code)")
    boolean productTypeExists(@Param("code") String code);
```

`ProductService`:

```java
    private String checkType(String productType) {
        if (!products.productTypeExists(productType)) {
            throw new BadRequestException("productType", "Tipo de producto inválido");
        }
        return productType;
    }
```

En `create`: `product.setProductType(checkType(request.productType()));`. En `update`: `if (request.productType() != null) product.setProductType(checkType(request.productType()));`.

`CategoryService`: en `create` y `update`, reemplazar `String slug = slugify(name);` por `String slug = requireSlug(name);` (en `update`, después del `findById`):

```java
    private static String requireSlug(String name) {
        String slug = slugify(name);
        if (slug.isEmpty()) {
            throw new BadRequestException("name", "Nombre inválido");
        }
        return slug;
    }
```

En los dos DTOs, sobre `basePrice` (import `jakarta.validation.constraints.DecimalMin`):

```java
        @DecimalMin(value = "0", message = "Precio base no puede ser negativo")
```

Los tests unitarios existentes que crean o actualizan con un tipo necesitan `when(products.productTypeExists("bebida")).thenReturn(true);` (con el tipo que use cada uno).

- [ ] **Step 4: Verde**

Run: `./mvnw -q test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -A app/backend
git commit -m "feat(catalog): reject invalid product types, prices and category names"
```

---

### Task 4: Modificadores inactivos ocultos

**Files:**
- Modify: `MAIN/catalog/entity/ProductModifier.java`, `MAIN/catalog/mapper/ProductMapper.java`
- Test: `TEST/catalog/ProductMapperTest.java` (nuevo)

**Interfaces:**
- Produces: `Boolean ProductModifier.getIsActive()`, por defecto `true`.

- [ ] **Step 1: Test en rojo**

```java
package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.entity.ProductModifier;
import com.alfredontdev.coffeevibes.catalog.mapper.ProductMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class ProductMapperTest {

    @Test
    void omitsInactiveModifiers() {
        Product latte = product(category("Café", "cafe"), "Latte", "bebida", "4.50");
        ProductModifier oat = new ProductModifier(latte, "Avena", BigDecimal.ONE);
        oat.setId(1);
        ProductModifier gone = new ProductModifier(latte, "Retirado", BigDecimal.ONE);
        gone.setId(2);
        gone.setIsActive(false);
        latte.getModifiers().add(oat);
        latte.getModifiers().add(gone);

        assertThat(new ProductMapper().toResponse(latte).modifiers())
                .extracting(m -> m.name())
                .containsExactly("Avena");
    }
}
```

- [ ] **Step 2: Ver el fallo**

Run: `./mvnw -q test -Dtest=ProductMapperTest`
Expected: error de compilación, `setIsActive` no existe.

- [ ] **Step 3: Implementar**

En `ProductModifier`:

```java
    /** Retired modifiers stay in the table: past order lines reference them. */
    @Column(nullable = false)
    private Boolean isActive = true;
```

En `ProductMapper.toResponse`, antes del `.sorted(...)` de modificadores: `.filter(ProductModifier::getIsActive)`.

- [ ] **Step 4: Verde**

Run: `./mvnw -q test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -A app/backend
git commit -m "feat(catalog): hide inactive product modifiers"
```

---

### Task 5: Primer administrador desde variables de entorno

**Files:**
- Create: `MAIN/users/service/AdminProperties.java`, `MAIN/users/service/AdminInitializer.java`, `TEST/users/AdminInitializerTest.java`, `TEST/users/AdminBootstrapE2ETest.java`
- Modify: `MAIN/users/repository/UserRepository.java`, `RES/application.yml`, `TRES/config/application.yml`, `app/backend/.env.example`

**Interfaces:**
- Consumes: `findByEmail` (Task 2), bean `PasswordEncoder`.
- Produces: `boolean UserRepository.existsByRole(Role role)`; `record AdminProperties(String email, String password, String name)` con prefijo `app.admin`.

- [ ] **Step 1: Tests en rojo**

```java
package com.alfredontdev.coffeevibes.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.users.entity.Role;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import com.alfredontdev.coffeevibes.users.service.AdminInitializer;
import com.alfredontdev.coffeevibes.users.service.AdminProperties;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AdminInitializerTest {

    @Mock UserRepository users;
    @Mock PasswordEncoder passwords;

    private void run(String email, String password, String name) {
        new AdminInitializer(new AdminProperties(email, password, name), users, passwords).run(null);
    }

    @Test
    void doesNothingWithoutCredentials() {
        run("", "", "");

        verifyNoInteractions(users, passwords);
    }

    @ParameterizedTest
    @CsvSource({"a@x.com,''", "'',secret123", "a@x.com,short"})
    void failsFastOnIncompleteOrWeakCredentials(String email, String password) {
        assertThatThrownBy(() -> run(email, password, ""))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(users);
    }

    @Test
    void createsTheAdminWithAnEncodedPassword() {
        when(users.findByEmail("a@x.com")).thenReturn(Optional.empty());
        when(passwords.encode("secret123")).thenReturn("hash");

        run("a@x.com", "secret123", "");

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getRole()).isEqualTo(Role.ADMIN);
        assertThat(saved.getValue().getPassword()).isEqualTo("hash");
        assertThat(saved.getValue().getName()).isEqualTo("Admin");
    }

    @Test
    void doesNothingWhenAnAdminAlreadyExists() {
        when(users.existsByRole(Role.ADMIN)).thenReturn(true);

        run("a@x.com", "secret123", "");

        verify(users, never()).save(any());
    }

    @Test
    void neverPromotesAnExistingAccount() {
        User customer = new User("a@x.com", "C", "h");
        when(users.findByEmail("a@x.com")).thenReturn(Optional.of(customer));

        run("a@x.com", "secret123", "");

        assertThat(customer.getRole()).isEqualTo(Role.CUSTOMER);
        verify(users, never()).save(any());
    }
}
```

```java
package com.alfredontdev.coffeevibes.users;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"app.admin.email=boot@x.com", "app.admin.password=secret123"})
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class AdminBootstrapE2ETest {

    @Autowired MockMvc mvc;

    @Test
    void theConfiguredAdminCanLogIn() throws Exception {
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"boot@x.com\",\"password\":\"secret123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.role").value("ADMIN"));
    }
}
```

- [ ] **Step 2: Ver el fallo**

Run: `./mvnw -q test -Dtest='Admin*Test'`
Expected: error de compilación, las clases no existen.

- [ ] **Step 3: Implementar**

`UserRepository`: `boolean existsByRole(Role role);` (import `Role`).

`AdminProperties.java`:

```java
package com.alfredontdev.coffeevibes.users.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.admin")
public record AdminProperties(String email, String password, String name) {}
```

`AdminInitializer.java`:

```java
package com.alfredontdev.coffeevibes.users.service;

import com.alfredontdev.coffeevibes.users.entity.Role;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Creates the first administrator, so no migration has to carry a password. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminInitializer implements ApplicationRunner {

    private static final int MIN_PASSWORD_LENGTH = 8;

    private final AdminProperties admin;
    private final UserRepository users;
    private final PasswordEncoder passwords;

    @Override
    public void run(ApplicationArguments args) {
        boolean hasEmail = StringUtils.hasText(admin.email());
        boolean hasPassword = StringUtils.hasText(admin.password());
        if (!hasEmail && !hasPassword) {
            return;
        }
        if (!hasEmail || !hasPassword || admin.password().length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException(
                    "ADMIN_EMAIL y ADMIN_PASSWORD (mínimo 8 caracteres) deben definirse juntos");
        }
        if (users.existsByRole(Role.ADMIN)) {
            return;
        }
        String email = admin.email().strip();
        // Registration does not verify emails: whoever holds this account may not own the address.
        if (users.findByEmail(email).isPresent()) {
            log.warn("ADMIN_EMAIL already belongs to a customer account; no administrator was created");
            return;
        }
        User user = new User(email,
                StringUtils.hasText(admin.name()) ? admin.name() : "Admin",
                passwords.encode(admin.password()));
        user.setRole(Role.ADMIN);
        users.save(user);
        log.info("First administrator created");
    }
}
```

`RES/application.yml`, dentro de `app:`:

```yaml
  admin:
    email: ${ADMIN_EMAIL:}
    password: ${ADMIN_PASSWORD:}
    name: ${ADMIN_NAME:}
```

`TRES/config/application.yml` (para que variables de la shell no afecten a los tests):

```yaml
app:
  admin:
    email: ""
    password: ""
```

`app/backend/.env.example`, al final:

```
# Primer administrador (opcional). Quitar tras el primer arranque.
ADMIN_EMAIL=
ADMIN_PASSWORD=
ADMIN_NAME=
```

- [ ] **Step 4: Verde**

Run: `./mvnw -q test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -A app/backend
git commit -m "feat(users): create the first administrator from environment variables"
```

---

### Task 6: V2, catálogo de ejemplo

**Files:**
- Create: `RES/db/seed/V2__sample_catalog.sql`, `TEST/shared/support/SeedCatalogTest.java`

**Interfaces:**
- Consumes: esquema V1 (Task 1).

- [ ] **Step 1: Test en rojo**

```java
package com.alfredontdev.coffeevibes.shared.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/seed")
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class SeedCatalogTest {

    @Autowired JdbcTemplate jdbc;

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from \"" + table + "\"", Integer.class);
    }

    @Test
    void loadsTheSampleCatalogAndNoAccounts() {
        assertThat(count("Category")).isEqualTo(5);
        assertThat(count("Product")).isEqualTo(10);
        assertThat(count("ProductSize")).isEqualTo(9);
        assertThat(count("ProductModifier")).isEqualTo(12);
        assertThat(count("User")).isZero();
    }

    @Test
    void sizePricesStartAtTheBasePrice() {
        assertThat(jdbc.queryForObject("""
                select string_agg(s."price"::text, ',' order by s."size")
                from "ProductSize" s join "Product" p on p."id" = s."productId" where p."name" = 'Espresso'
                """, String.class)).isEqualTo("8.00,10.00,12.00");
    }
}
```

- [ ] **Step 2: Ver el fallo**

Run: `./mvnw -q test -Dtest=SeedCatalogTest`
Expected: FAIL (ubicación `db/seed` inexistente o conteos en 0).

- [ ] **Step 3: Escribir `RES/db/seed/V2__sample_catalog.sql`**

```sql
-- Sample catalog taken from the Express seed. No accounts, passwords, addresses or orders.
INSERT INTO "Category" ("name", "slug") VALUES
    ('Cafe en Grano', 'cafe-en-grano'),
    ('Cafe Molido', 'cafe-molido'),
    ('Bebidas Calientes', 'bebidas-calientes'),
    ('Bebidas Frias', 'bebidas-frias'),
    ('Accesorios', 'accesorios');

INSERT INTO "Product" ("name", "description", "imageUrl", "categoryId", "productType", "basePrice", "stock", "hasSizes")
SELECT v.name, v.description, v.image, c."id", v.type, v.price, v.stock, v.sizes
FROM (VALUES
    ('Cafe Arábica Peruano', 'Cafe de especialidad cultivado en las alturas de Chanchamayo',
     'https://images.unsplash.com/photo-1559056199-641a0ac8b55e', 'cafe-en-grano', 'grano', 25.00, 50, false),
    ('Cafe Colombiano Supremo', 'Cafe colombiano de exportacion, sabor suave y aroma intenso',
     'https://images.unsplash.com/photo-1587734195503-904fca47e0e9', 'cafe-en-grano', 'grano', 28.00, 40, false),
    ('Cafe Molido Clasico', 'Cafe molido para preparacion en filtro o prensa francesa',
     'https://images.unsplash.com/photo-1514432324607-a09d9b4aefda', 'cafe-molido', 'molido', 22.00, 60, false),
    ('Cafe Molido Descafeinado', 'Cafe molido descafeinado, mismo sabor sin la cafeina',
     'https://images.unsplash.com/photo-1509042239860-f550ce710b93', 'cafe-molido', 'molido', 24.00, 30, false),
    ('Espresso', 'Cafe espresso clasico',
     'https://images.unsplash.com/photo-1510707577719-ae7c14805e3a', 'bebidas-calientes', 'bebida', 8.00, 100, true),
    ('Cafe Latte', 'Cafe latte con leche vaporizada',
     'https://images.unsplash.com/photo-1572442388796-11668a67e53d', 'bebidas-calientes', 'bebida', 10.00, 80, true),
    ('Cold Brew', 'Cafe de extraccion en frio, suave y refrescante',
     'https://images.unsplash.com/photo-1461023058943-07fcbe16d735', 'bebidas-frias', 'bebida', 12.00, 60, true),
    ('Frappe de Cafe', 'Cafe frappe con hielo y crema',
     'https://images.unsplash.com/photo-1525803377221-718e83daef4f', 'bebidas-frias', 'bebida', 14.00, 50, false),
    ('Taza Ceramica Coffee Vibes', 'Taza de ceramica con logo de Coffee Vibes',
     'https://images.unsplash.com/photo-1514228742587-6b1558fcca3d', 'accesorios', 'accesorio', 18.00, 30, false),
    ('Prensa Francesa', 'Prensa francesa de vidrio para preparar cafe',
     'https://images.unsplash.com/photo-1568640347023-a616a30bc3bd', 'accesorios', 'accesorio', 45.00, 20, false)
) AS v(name, description, image, slug, type, price, stock, sizes)
JOIN "Category" c ON c."slug" = v.slug;

INSERT INTO "ProductSize" ("productId", "size", "price")
SELECT p."id", v.size::"Size", p."basePrice" + v.extra
FROM "Product" p
CROSS JOIN (VALUES ('SMALL', 0.00), ('MEDIUM', 2.00), ('LARGE', 4.00)) AS v(size, extra)
WHERE p."hasSizes";

INSERT INTO "ProductModifier" ("productId", "name", "extraPrice")
SELECT p."id", v.name, v.price
FROM "Product" p
CROSS JOIN (VALUES
    ('Shot extra de espresso', 2.00),
    ('Leche de almendras', 1.50),
    ('Crema batida', 1.00)
) AS v(name, price)
WHERE p."productType" = 'bebida';
```

- [ ] **Step 4: Verde**

Run: `./mvnw -q test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -A app/backend
git commit -m "feat(db): add sample catalog migration"
```

---

### Task 7: Documentación y comprobación final

Solo documentación; no sube versión.

**Files:**
- Modify: `CLAUDE.md`, `docs/superpowers/specs/2026-12-22-spring-boot-migration-design.md`, `README.md`, `docs/pendientes.md`, `docs/auditoria-base-de-datos.md`

- [ ] **Step 1: `CLAUDE.md`**

- Sección "Base de datos": el esquema es de Spring y se gestiona con Flyway (`db/migration` esquema, `db/seed` datos de ejemplo), `ddl-auto=validate`, base Neon nueva y vacía; una migración aplicada no se edita, se agrega otra. Listar `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `ADMIN_NAME`.
- Convenciones: reemplazar "Tests de integración y e2e corren contra el esquema real de Prisma…" por "corren contra Flyway sobre un PostgreSQL vacío; `db/seed` solo en `SeedCatalogTest`". Mantener la nota de identificadores entrecomillados.
- Anotar que Express ya no es compatible con la base y queda como referencia de contrato.
- Versionado: agregar `alpha.2.1` esquema con Flyway.

- [ ] **Step 2: Spec de migración**

Bajo el encabezado, agregar:

```markdown
**Actualización 2026-12-26:** el esquema ya no lo gestiona Prisma sino Flyway, sobre una base vacía. Ver `2026-12-26-db-schema-flyway-design.md`, que prevalece en todo lo relativo a la base de datos (incluidos `Payment` 1:N y el estado `CANCELLED`).
```

- [ ] **Step 3: `README.md`**

Versión `2.0.0-alpha.2.1`; stack "esquema gestionado con Flyway"; estructura (legacy es solo referencia); quitar el paso de `prisma migrate deploy` (basta crear el contenedor y arrancar el backend); en Compose, "la base debe existir; el backend crea el esquema"; tabla de variables con `ADMIN_*`; Tests: "Flyway sobre Testcontainers"; modelo de datos con `ProductType`, copias en el pedido, `Payment` 1:N y `CANCELLED`. Agregar:

```markdown
## Conectar una base vacía de Neon

1. Crear una base **nueva** en Neon. No reutilizar la de Express: Flyway se niega a migrar una base con tablas y el arranque falla.
2. Copiar la cadena de **conexión directa** (host sin `-pooler`): Flyway toma un bloqueo de sesión que el pooler en modo transacción no garantiza.
3. Definir las variables:
   - `DB_URL=jdbc:postgresql://<host>/<base>?sslmode=require`
   - `DB_USER=<usuario>`
   - `DB_PASSWORD=<contraseña>`
4. Arrancar el backend. Flyway aplica V1 (esquema) y V2 (catálogo de ejemplo).
5. Para el primer administrador, definir `ADMIN_EMAIL` y `ADMIN_PASSWORD` antes de arrancar y quitarlas después.
```

- [ ] **Step 4: `docs/pendientes.md`**

Actualizar "Última revisión". Validar cada ítem abierto contra el código y:

- Mover a "Resueltos": "Los emails distinguen mayúsculas" (commit de Task 2).
- Descartar, con motivo "base nueva y vacía": "cuentas que Express ya vinculó con Google", "`seed.js` y rol `OWNER`" (dejar abierto solo que el frontend aún menciona `OWNER`).
- Actualizar: la ruta de migraciones en tests ya no aplica (resuelto, Task 1); el motivo de `@Version` descartado y del JWT tras vincular Google ya no puede ser "lo gestiona Prisma": reabrir como decisión con una migración Flyway.
- Agregar:

```markdown
### Para la etapa `addresses`
- Desmarcar la dirección default anterior y marcar la nueva en la misma transacción: el índice único parcial rechaza dos defaults y Express lo hacía sin transacción. Cubrir la carrera (409 o reintento).
- Validar calle y ciudad no vacías en el DTO; la base ya lo exige.
- Responder sin `createdAt`, como hoy lo espera el frontend (la columna existe y no se expone).

### Para la etapa `orders`
- **Crítico:** comprobar que `addressId` es del usuario y responder con el error de contrato (la base lo impide, pero saldría como 409 genérico).
- **Alta:** comprobar y descontar stock dentro de la transacción con `UPDATE ... SET stock = stock - n WHERE stock >= n`, sumando las líneas del mismo producto.
- **Alta:** definir cuándo se reserva y cuándo se libera el stock; no permitir pagar un pedido sin stock reservado.
- **Media:** definir las transiciones de estado válidas (hoy un admin puede pasar de `PENDING` a `DELIVERED`).
- **Media:** exigir tamaño en productos con `hasSizes`; rechazar modificadores inactivos o de otro producto y tamaños de otro producto.
- **Media:** cancelación y vencimiento de pedidos `PENDING`. `CANCELLED` existe en la base, pero la API no lo asigna ni lo acepta hasta que el frontend lo conozca.
- Copiar dirección, nombre de producto, tamaño y nombre de modificador al crear el pedido, y construir `address`, `product.name`, `productSize` y `modifier.name` de la respuesta desde esas copias, también si la dirección se borró (`addressId` en `null`).
- Paginar el listado de pedidos si el contrato lo permite.

### Para la etapa `payments`
- **Crítico:** procesar cada pago una sola vez, dentro de una transacción; un rechazo repetido (verify o webhook) no puede reponer stock dos veces.
- **Alta:** pasar a `PAID` solo desde `PENDING`.
- Registrar una fila por intento (`Payment` 1:N) y devolver un solo `payment`: el aprobado o, si no hay, el más reciente.
- Un segundo cobro aprobado del mismo pedido se puede guardar; decidir cómo avisar y reembolsar.
```

Fusionar el ítem previo "Decremento atómico de stock" con el segundo punto de `orders`.

- [ ] **Step 5: `docs/auditoria-base-de-datos.md`**

Agregar bajo la fecha: `**Estado 2026-12-26:** las secciones 2, 3, 4 y los tipos se aplicaron en V1 sobre una base nueva; la sección 1 sigue en docs/pendientes.md. Las consultas sobre Neon corresponden a la base antigua.`

- [ ] **Step 6: Comprobación final**

```bash
cd app/backend
./mvnw -q clean test
docker run -d --rm --name cv-plan4-db -p 55432:5432 -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=coffeevibes postgres:16-alpine
DB_URL=jdbc:postgresql://localhost:55432/coffeevibes ADMIN_EMAIL=admin@local.test ADMIN_PASSWORD=local-secret-123 PORT=3999 ./mvnw spring-boot:run
```

El último comando se corre en segundo plano. Comprobar: el log muestra dos migraciones aplicadas; `curl http://localhost:3999/api/health` responde `success:true`; `curl http://localhost:3999/api/products` lista 10 productos; el login del administrador devuelve 200. Detener **solo** ese proceso y `docker stop cv-plan4-db`.

- [ ] **Step 7: Commit**

```bash
git add CLAUDE.md README.md docs
git commit -m "docs: document the Flyway-managed schema and pending work"
```
