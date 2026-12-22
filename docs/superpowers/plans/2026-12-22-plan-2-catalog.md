# Catalog Module Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Migrate products and categories from the Express backend to Spring Boot with the same API contract, validated end to end against the real Prisma schema.

**Architecture:** Package-by-feature `catalog/` (controller → service → repository, plus entity, dto, mapper). Entities map the Prisma-created tables (quoted camelCase identifiers, native Postgres enum `Size`). Requests and responses are separate record DTOs; entities never reach the JSON. Tests run against a Testcontainers Postgres that executes the Prisma migration SQL files, with `ddl-auto=validate`.

**Tech Stack:** Java 21, Spring Boot 4.2.1, Spring Data JPA/Hibernate, Spring Security (`@PreAuthorize`), Jakarta Validation, Lombok (entities only), JUnit 5, Mockito, MockMvc, Testcontainers (PostgreSQL 16).

**Spec:** `docs/superpowers/specs/2026-12-22-catalog-module-design.md` (binding). General spec: `docs/superpowers/specs/2026-12-22-spring-boot-migration-design.md`. Express reference: `app/legacy-backend-express/src/modules/catalog/`.

## Global Constraints

- Work in `app/backend`; run Maven from there with `./mvnw`. Docker must be running for every test.
- Base package `com.alfredontdev.coffeevibes`; this plan adds `catalog` and `shared.api`.
- Commits: Conventional Commits; **NEVER add a `Co-Authored-By` trailer or any attribution line** (explicit user instruction). Do not commit `.env` or credentials. Do not push or merge.
- Do not modify `app/frontend` or `app/legacy-backend-express`.
- Context path `/api` (MockMvc tests use paths without it). Success envelope: `{"success":true,"data":...,"message"?,"pagination"?}`; errors use the existing `ErrorResponse` envelope.
- Money as `BigDecimal` `@Column(precision = 10, scale = 2)`; serialized in JSON **as strings with 2 decimals** (`"4.50"`).
- Dates: entities use `LocalDateTime` (the Prisma columns are `TIMESTAMP(3)` without time zone, UTC); DTOs expose `Instant`.
- Role for all write endpoints: `hasRole('ADMIN')` only (the `Role` enum has only `CUSTOMER`/`ADMIN`; Express's `OWNER` never existed).
- Express messages are copied literally (Spanish). Exact strings are in each task.
- Spring Boot 4 package moves: Jackson 3 is `tools.jackson.databind`, Jackson annotations stay `com.fasterxml.jackson.annotation`; test slices live in `org.springframework.boot.<starter>.test.autoconfigure`. If an import in this plan does not resolve, find the real one in the jar; do not change the design.
- YAGNI: no MapStruct, no sizes/modifiers write API, no extra dependencies.
- TDD: failing test first, minimal implementation, then green.

### Decisions already taken (deviations from Express, all minimal)

1. `categoryId` that does not exist on create/update → 404 `NOT_FOUND` "Categoría no encontrada" (Express: 500 from the FK).
2. `limit` is capped at 100; `page < 1` → 1; `limit < 1` → 20. Non-numeric `page`/`limit`/`categoryId` → 400 `VALIDATION_ERROR` (Express: NaN).
3. In `PUT`, a JSON `null` or absent field means "no change" (records cannot tell them apart); Express would set `null`.
4. A non-decimal `basePrice` string such as `"abc"` fails JSON parsing → 400 `BAD_REQUEST` "Cuerpo de la petición inválido" (Express: 400 `VALIDATION_ERROR`).
5. Name validation uses `@NotBlank` (rejects whitespace-only), slightly stricter than Express `notEmpty`.
6. Decimals serialize with scale 2 (`"4.50"`); Express/Prisma printed `"4.5"`.

---

## File Structure

```
app/backend/src/main/java/com/alfredontdev/coffeevibes/
├── shared/api/ApiResponse.java
├── shared/security/SecurityConfig.java                (modify: public GET matchers)
└── catalog/
    ├── entity/{Size,Category,Product,ProductSize,ProductModifier}.java
    ├── repository/{CategoryRepository,ProductRepository,ProductSpecifications,ActiveProductRef}.java
    ├── dto/{CategorySummary,CategoryResponse,ProductIdResponse,CategoryRequest,
    │        SizeResponse,ModifierResponse,ProductResponse,ProductPage,
    │        CreateProductRequest,UpdateProductRequest,StockRequest}.java
    ├── mapper/ProductMapper.java
    ├── service/{CategoryService,ProductService}.java
    └── controller/{CategoryController,ProductController}.java
app/backend/src/main/resources/application.yml         (modify: naming/quoting/UTC)
app/backend/src/test/java/com/alfredontdev/coffeevibes/
├── shared/support/PostgresTestContainerConfig.java    (modify: Prisma init scripts)
├── shared/support/PrismaSchemaTest.java
└── catalog/{CatalogFixtures,CatalogRepositoryTest,CategoryServiceTest,CategoryE2ETest,
             ProductServiceTest,ProductReadE2ETest,ProductWriteE2ETest,CatalogContractE2ETest}.java
```

---

### Task 1: Test infrastructure with the real Prisma schema

**Files:**
- Modify: `app/backend/src/test/java/com/alfredontdev/coffeevibes/shared/support/PostgresTestContainerConfig.java`
- Create: `app/backend/src/test/java/com/alfredontdev/coffeevibes/shared/support/PrismaSchemaTest.java`

**Interfaces:**
- Consumes: Prisma migrations at `app/legacy-backend-express/prisma/migrations/*/migration.sql` (relative to `app/backend`: `../legacy-backend-express/prisma/migrations`).
- Produces: `PostgresTestContainerConfig` whose container boots with the full Prisma schema applied (tables `"Category"`, `"Product"`, `"ProductSize"`, `"ProductModifier"`, enums `"Size"`, `"Role"`, ...). Every later test imports it unchanged.

The official `postgres` image runs every `*.sql` in `/docker-entrypoint-initdb.d` in alphabetical order with `ON_ERROR_STOP=1`. Migration directory names start with a timestamp, so copying each `migration.sql` as `<dirname>.sql` preserves the order.

- [ ] **Step 1: Write the failing test**

Create `PrismaSchemaTest.java`:

```java
package com.alfredontdev.coffeevibes.shared.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class PrismaSchemaTest {

    @Autowired JdbcTemplate jdbc;

    @Test
    void catalogTablesFromPrismaExist() {
        Integer tables = jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema = 'public'
                  and table_name in ('Category', 'Product', 'ProductSize', 'ProductModifier')
                """, Integer.class);
        assertThat(tables).isEqualTo(4);
    }

    @Test
    void sizeEnumHasThreeValues() {
        Integer labels = jdbc.queryForObject("""
                select count(*) from pg_enum e join pg_type t on t.oid = e.enumtypid
                where t.typname = 'Size'
                """, Integer.class);
        assertThat(labels).isEqualTo(3);
    }

    @Test
    void lastMigrationLeavesRoleWithCustomerAndAdminOnly() {
        String roles = jdbc.queryForObject("""
                select string_agg(e.enumlabel, ',' order by e.enumsortorder)
                from pg_enum e join pg_type t on t.oid = e.enumtypid
                where t.typname = 'Role'
                """, String.class);
        assertThat(roles).isEqualTo("CUSTOMER,ADMIN");
    }
}
```

- [ ] **Step 2: Run it to verify it fails**

Run (from `app/backend`): `./mvnw -q test -Dtest=PrismaSchemaTest`
Expected: FAIL — the tables count is 0 (the container starts empty) and the role query returns null.

- [ ] **Step 3: Load the Prisma migrations into the container**

Replace `PostgresTestContainerConfig.java` with:

```java
package com.alfredontdev.coffeevibes.shared.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestContainerConfig {

    /** Prisma owns the schema; tests run against the very same migration files. Maven runs from app/backend. */
    private static final Path PRISMA_MIGRATIONS =
            Path.of("..", "legacy-backend-express", "prisma", "migrations");

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        PostgreSQLContainer container = new PostgreSQLContainer("postgres:16-alpine");
        for (Path sql : prismaMigrations()) {
            String name = sql.getParent().getFileName() + ".sql";
            container.withCopyFileToContainer(
                    MountableFile.forHostPath(sql), "/docker-entrypoint-initdb.d/" + name);
        }
        return container;
    }

    private static List<Path> prismaMigrations() {
        try (Stream<Path> dirs = Files.list(PRISMA_MIGRATIONS)) {
            List<Path> scripts = dirs.filter(Files::isDirectory)
                    .sorted()
                    .map(d -> d.resolve("migration.sql"))
                    .filter(Files::exists)
                    .toList();
            if (scripts.isEmpty()) {
                throw new IllegalStateException("No Prisma migrations found in " + PRISMA_MIGRATIONS.toAbsolutePath());
            }
            return scripts;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read Prisma migrations in " + PRISMA_MIGRATIONS.toAbsolutePath(), e);
        }
    }
}
```

The default Postgres wait strategy already waits for the restart that follows the init scripts, so no extra wait strategy is needed.

- [ ] **Step 4: Run it to verify it passes**

Run: `./mvnw -q test -Dtest=PrismaSchemaTest`
Expected: PASS (3 tests).

- [ ] **Step 5: Run the whole suite**

Run: `./mvnw -q test`
Expected: BUILD SUCCESS, no failures (the existing 37 tests plus these 3; the schema is simply present now).

- [ ] **Step 6: Commit**

```bash
git add app/backend/src/test/java/com/alfredontdev/coffeevibes/shared/support
git commit -m "test(shared): run Prisma migrations in the Testcontainers Postgres"
```

---

### Task 2: Entities and repositories

**Files:**
- Modify: `app/backend/src/main/resources/application.yml`
- Create: `catalog/entity/{Size,Category,Product,ProductSize,ProductModifier}.java`
- Create: `catalog/repository/{CategoryRepository,ProductRepository,ProductSpecifications,ActiveProductRef}.java`
- Create (test): `catalog/CatalogFixtures.java`, `catalog/CatalogRepositoryTest.java`

(All main paths below are under `app/backend/src/main/java/com/alfredontdev/coffeevibes/`; test paths under `app/backend/src/test/java/com/alfredontdev/coffeevibes/`.)

**Interfaces:**
- Consumes: `PostgresTestContainerConfig` (Task 1).
- Produces (used by every later task):
  - `enum Size { SMALL, MEDIUM, LARGE }`
  - `Category`: `Integer id`, `String name`, `String slug`; constructors `Category()` and `Category(String name, String slug)`; Lombok getters/setters.
  - `Product`: `Integer id`, `String name`, `String description`, `String imageUrl`, `Category category`, `String productType`, `Boolean hasSizes`, `BigDecimal basePrice`, `Integer stock`, `Boolean isActive`, `LocalDateTime createdAt`, `LocalDateTime updatedAt`, `List<ProductSize> sizes`, `List<ProductModifier> modifiers`. Lombok accessors are `getHasSizes()/setHasSizes(..)`, `getIsActive()/setIsActive(..)`.
  - `ProductSize(Product product, Size size, BigDecimal price)`, getters `getId() getProduct() getSize() getPrice()`.
  - `ProductModifier(Product product, String name, BigDecimal extraPrice)`, getters `getId() getProduct() getName() getExtraPrice()`.
  - `CategoryRepository extends JpaRepository<Category,Integer>`: `Optional<Category> findBySlug(String)`, `boolean existsBySlug(String)`.
  - `ProductRepository extends JpaRepository<Product,Integer>, JpaSpecificationExecutor<Product>`: `Page<Product> findAll(Specification<Product>, Pageable)` (category fetched), `Optional<Product> findDetailedById(Integer)` (category fetched), `List<ActiveProductRef> findActiveRefs()`.
  - `ProductSpecifications.active(Integer categoryId, String productType)` → `Specification<Product>` (active only, optional filters).
  - `interface ActiveProductRef { Integer getCategoryId(); Integer getId(); }`
  - `CatalogFixtures.category(name, slug)` and `CatalogFixtures.product(category, name, productType, basePrice)` (unsaved entities).

- [ ] **Step 1: Write the failing tests**

`catalog/CatalogFixtures.java`:

```java
package com.alfredontdev.coffeevibes.catalog;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import java.math.BigDecimal;

public final class CatalogFixtures {

    private CatalogFixtures() {}

    public static Category category(String name, String slug) {
        return new Category(name, slug);
    }

    /** Unsaved, active product with no sizes or modifiers. */
    public static Product product(Category category, String name, String productType, String basePrice) {
        Product p = new Product();
        p.setName(name);
        p.setCategory(category);
        p.setProductType(productType);
        p.setHasSizes(false);
        p.setBasePrice(new BigDecimal(basePrice));
        p.setStock(0);
        p.setIsActive(true);
        return p;
    }
}
```

`catalog/CatalogRepositoryTest.java`:

```java
package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.entity.ProductModifier;
import com.alfredontdev.coffeevibes.catalog.entity.ProductSize;
import com.alfredontdev.coffeevibes.catalog.entity.Size;
import com.alfredontdev.coffeevibes.catalog.repository.ActiveProductRef;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductSpecifications;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class CatalogRepositoryTest {

    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;
    @Autowired EntityManager em;

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    @Test
    void mapsProductWithSizesAndModifiersAgainstThePrismaSchema() {
        Category cafe = categories.save(category("Café", "cafe"));
        Product latte = products.save(product(cafe, "Latte", "bebida", "4.50"));
        em.persist(new ProductSize(latte, Size.SMALL, new BigDecimal("3.50")));
        em.persist(new ProductModifier(latte, "Leche de avena", new BigDecimal("0.80")));
        em.flush();
        em.clear();

        Product loaded = products.findDetailedById(latte.getId()).orElseThrow();

        assertThat(loaded.getCategory().getSlug()).isEqualTo("cafe");
        assertThat(loaded.getBasePrice()).isEqualByComparingTo("4.50");
        assertThat(loaded.getIsActive()).isTrue();
        assertThat(loaded.getHasSizes()).isFalse();
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
        assertThat(loaded.getSizes()).singleElement().satisfies(s -> {
            assertThat(s.getSize()).isEqualTo(Size.SMALL);
            assertThat(s.getPrice()).isEqualByComparingTo("3.50");
        });
        assertThat(loaded.getModifiers()).singleElement()
                .satisfies(m -> assertThat(m.getName()).isEqualTo("Leche de avena"));
    }

    @Test
    void activeSpecFiltersByCategoryAndTypeAndPagesNewestFirst() {
        Category cafe = categories.save(category("Café", "cafe"));
        Category accesorios = categories.save(category("Accesorios", "accesorios"));
        Product a = products.save(product(cafe, "A", "grano", "10.00"));
        Product b = products.save(product(cafe, "B", "grano", "11.00"));
        Product hidden = product(cafe, "Oculto", "grano", "12.00");
        hidden.setIsActive(false);
        products.save(hidden);
        products.save(product(accesorios, "C", "accesorio", "5.00"));
        em.flush();
        em.clear();

        Page<Product> all = products.findAll(ProductSpecifications.active(null, null), PageRequest.of(0, 2, NEWEST_FIRST));
        Page<Product> cafeGrano = products.findAll(ProductSpecifications.active(cafe.getId(), "grano"), PageRequest.of(0, 10, NEWEST_FIRST));

        assertThat(all.getTotalElements()).isEqualTo(3);
        assertThat(all.getContent()).hasSize(2);
        assertThat(all.getContent().get(0).getName()).isEqualTo("C");
        assertThat(cafeGrano.getContent()).extracting(Product::getName).containsExactly("B", "A");
        assertThat(cafeGrano.getContent().get(0).getId()).isGreaterThan(a.getId()).isEqualTo(b.getId());
    }

    @Test
    void activeRefsListsOnlyActiveProducts() {
        Category cafe = categories.save(category("Café", "cafe"));
        Product visible = products.save(product(cafe, "Visible", "grano", "10.00"));
        Product hidden = product(cafe, "Oculto", "grano", "12.00");
        hidden.setIsActive(false);
        products.save(hidden);

        List<ActiveProductRef> refs = products.findActiveRefs();

        assertThat(refs).extracting(ActiveProductRef::getId).containsExactly(visible.getId());
        assertThat(refs.get(0).getCategoryId()).isEqualTo(cafe.getId());
    }

    @Test
    void slugLookups() {
        categories.save(category("Café", "cafe"));

        assertThat(categories.existsBySlug("cafe")).isTrue();
        assertThat(categories.existsBySlug("te")).isFalse();
        assertThat(categories.findBySlug("cafe")).isPresent();
    }
}
```

- [ ] **Step 2: Run to verify it fails**

Run: `./mvnw -q test -Dtest=CatalogRepositoryTest`
Expected: FAIL to compile (entities and repositories do not exist).

- [ ] **Step 3: Configure naming, quoting and UTC**

In `application.yml`, replace the `spring.jpa` block with:

```yaml
  jpa:
    hibernate:
      ddl-auto: validate
      naming:
        physical-strategy: org.hibernate.boot.model.naming.PhysicalNamingStrategyStandardImpl
    open-in-view: false
    properties:
      hibernate:
        globally_quoted_identifiers: true
        jdbc:
          time_zone: UTC
```

Why: Prisma created `"Product"`, `"categoryId"`, `"basePrice"` (quoted, camelCase). Boot's default physical strategy would snake_case them; the standard strategy plus global quoting reproduces the names exactly. `application-dev.yml` and `application-prod.yml` do not touch these keys.

- [ ] **Step 4: Create the entities**

`catalog/entity/Size.java`:

```java
package com.alfredontdev.coffeevibes.catalog.entity;

public enum Size { SMALL, MEDIUM, LARGE }
```

`catalog/entity/Category.java`:

```java
package com.alfredontdev.coffeevibes.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Getter
@Setter
@NoArgsConstructor
public class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true)
    private String name;

    @Column(nullable = false, unique = true)
    private String slug;

    public Category(String name, String slug) {
        this.name = name;
        this.slug = slug;
    }
}
```

`catalog/entity/Product.java`:

```java
package com.alfredontdev.coffeevibes.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;

@Entity
@Getter
@Setter
@NoArgsConstructor
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false)
    private String name;

    private String description;

    private String imageUrl;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "categoryId", nullable = false)
    private Category category;

    @Column(nullable = false)
    private String productType;

    @Column(nullable = false)
    private Boolean hasSizes;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal basePrice;

    @Column(nullable = false)
    private Integer stock;

    @Column(nullable = false)
    private Boolean isActive;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "product")
    @BatchSize(size = 50)
    private List<ProductSize> sizes = new ArrayList<>();

    @OneToMany(mappedBy = "product")
    @BatchSize(size = 50)
    private List<ProductModifier> modifiers = new ArrayList<>();

    /** Prisma's @updatedAt is client-side, so the database has no default for it. Always UTC. */
    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = LocalDateTime.now(ZoneOffset.UTC);
    }
}
```

`catalog/entity/ProductSize.java`:

```java
package com.alfredontdev.coffeevibes.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Getter
@Setter
@NoArgsConstructor
public class ProductSize {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "productId", nullable = false)
    private Product product;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private Size size;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    public ProductSize(Product product, Size size, BigDecimal price) {
        this.product = product;
        this.size = size;
        this.price = price;
    }
}
```

`catalog/entity/ProductModifier.java`:

```java
package com.alfredontdev.coffeevibes.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Getter
@Setter
@NoArgsConstructor
public class ProductModifier {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "productId", nullable = false)
    private Product product;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal extraPrice;

    public ProductModifier(Product product, String name, BigDecimal extraPrice) {
        this.product = product;
        this.name = name;
        this.extraPrice = extraPrice;
    }
}
```

- [ ] **Step 5: Create the repositories**

`catalog/repository/ActiveProductRef.java`:

```java
package com.alfredontdev.coffeevibes.catalog.repository;

public interface ActiveProductRef {
    Integer getCategoryId();

    Integer getId();
}
```

`catalog/repository/CategoryRepository.java`:

```java
package com.alfredontdev.coffeevibes.catalog.repository;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<Category, Integer> {

    Optional<Category> findBySlug(String slug);

    boolean existsBySlug(String slug);
}
```

`catalog/repository/ProductSpecifications.java`:

```java
package com.alfredontdev.coffeevibes.catalog.repository;

import com.alfredontdev.coffeevibes.catalog.entity.Product;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;

public final class ProductSpecifications {

    private ProductSpecifications() {}

    /** Active products, optionally filtered; a null or empty filter is ignored (Express truthiness). */
    public static Specification<Product> active(Integer categoryId, String productType) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isTrue(root.get("isActive")));
            if (categoryId != null) {
                predicates.add(cb.equal(root.get("category").get("id"), categoryId));
            }
            if (productType != null && !productType.isEmpty()) {
                predicates.add(cb.equal(root.get("productType"), productType));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
```

`catalog/repository/ProductRepository.java`:

```java
package com.alfredontdev.coffeevibes.catalog.repository;

import com.alfredontdev.coffeevibes.catalog.entity.Product;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface ProductRepository extends JpaRepository<Product, Integer>, JpaSpecificationExecutor<Product> {

    @Override
    @EntityGraph(attributePaths = "category")
    Page<Product> findAll(Specification<Product> spec, Pageable pageable);

    @EntityGraph(attributePaths = "category")
    Optional<Product> findDetailedById(Integer id);

    @Query("select p.category.id as categoryId, p.id as id from Product p where p.isActive = true")
    List<ActiveProductRef> findActiveRefs();
}
```

- [ ] **Step 6: Run to verify it passes**

Run: `./mvnw -q test -Dtest=CatalogRepositoryTest`
Expected: PASS (4 tests). `ddl-auto=validate` runs here against the Prisma schema, so a wrong column name or type fails at startup.

If Hibernate validation rejects `ProductSize.size` (named enum type mismatch), change that field's annotation to:

```java
@Enumerated(EnumType.STRING)
@JdbcTypeCode(SqlTypes.NAMED_ENUM)
@Column(name = "size", nullable = false, columnDefinition = "\"Size\"")
private Size size;
```

and re-run. Do not switch to `ddl-auto=none`/`create-drop` to get green.

- [ ] **Step 7: Run the whole suite**

Run: `./mvnw -q test`
Expected: BUILD SUCCESS. `CoffeeVibesBackendApplicationTests.contextLoads` now also validates the four catalog tables.

- [ ] **Step 8: Commit**

```bash
git add app/backend/src
git commit -m "feat(catalog): add entities and repositories mapped to the Prisma schema"
```

---

### Task 3: Categories (API envelope, DTOs, service, controller, security)

**Files (main, under `app/backend/src/main/java/com/alfredontdev/coffeevibes/`):**
- Create: `shared/api/ApiResponse.java`
- Create: `catalog/dto/{CategorySummary,ProductIdResponse,CategoryResponse,CategoryRequest}.java`
- Create: `catalog/service/CategoryService.java`, `catalog/controller/CategoryController.java`
- Modify: `shared/security/SecurityConfig.java`
- Test: `catalog/CategoryServiceTest.java`, `catalog/CategoryE2ETest.java` (under `app/backend/src/test/java/com/alfredontdev/coffeevibes/`)

**Interfaces:**
- Consumes: `Category`, `CategoryRepository`, `ProductRepository.findActiveRefs()`, `ActiveProductRef` (Task 2); `AppException(HttpStatus, String code, String message)`; `JwtService.generateToken(Integer, String, String)`.
- Produces:
  - `ApiResponse<T>(boolean success, T data, String message, Pagination pagination)` with `record Pagination(int page, int limit, long total, int totalPages)` and factories `ok(T)`, `ok(T, String message)`, `page(T, Pagination)`, `message(String)`; null fields omitted.
  - `CategorySummary(Integer id, String name, String slug)`, `ProductIdResponse(Integer id)`, `CategoryResponse(Integer id, String name, String slug, List<ProductIdResponse> products)` (`products` omitted when null), `CategoryRequest(String name)`.
  - `CategoryService`: `List<CategoryResponse> list()`, `CategoryResponse create(String name)`, `CategoryResponse update(Integer id, String name)`, `static String slugify(String)`.
  - Public (no auth) `GET /products`, `GET /products/**`, `GET /categories`, `GET /categories/**` in `SecurityConfig`.

- [ ] **Step 1: Write the failing unit test**

`catalog/CategoryServiceTest.java`:

```java
package com.alfredontdev.coffeevibes.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.catalog.dto.CategoryResponse;
import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.repository.ActiveProductRef;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.catalog.service.CategoryService;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    @Mock CategoryRepository categories;
    @Mock ProductRepository products;
    @InjectMocks CategoryService service;

    private static Category category(int id, String name, String slug) {
        Category c = new Category(name, slug);
        c.setId(id);
        return c;
    }

    private static ActiveProductRef ref(int categoryId, int id) {
        return new ActiveProductRef() {
            public Integer getCategoryId() { return categoryId; }
            public Integer getId() { return id; }
        };
    }

    @Test
    void slugifyStripsAccentsAndCollapsesSeparators() {
        assertThat(CategoryService.slugify("Café Molido!")).isEqualTo("cafe-molido");
        assertThat(CategoryService.slugify("  Té & Infusiones  ")).isEqualTo("te-infusiones");
        assertThat(CategoryService.slugify("ÑANDÚ")).isEqualTo("nandu");
    }

    @Test
    void listGroupsActiveProductIdsPerCategory() {
        when(categories.findAll(Sort.by("name"))).thenReturn(List.of(
                category(1, "Accesorios", "accesorios"), category(2, "Café", "cafe")));
        when(products.findActiveRefs()).thenReturn(List.of(ref(2, 10), ref(2, 11)));

        List<CategoryResponse> result = service.list();

        assertThat(result).extracting(CategoryResponse::name).containsExactly("Accesorios", "Café");
        assertThat(result.get(0).products()).isEmpty();
        assertThat(result.get(1).products()).extracting(p -> p.id()).containsExactly(10, 11);
    }

    @Test
    void createStoresNameAndGeneratedSlug() {
        when(categories.existsBySlug("cafe-molido")).thenReturn(false);
        when(categories.save(any(Category.class))).thenAnswer(i -> i.getArgument(0));

        CategoryResponse created = service.create("Café Molido");

        assertThat(created.name()).isEqualTo("Café Molido");
        assertThat(created.slug()).isEqualTo("cafe-molido");
        assertThat(created.products()).isNull();
    }

    @Test
    void createWithExistingSlugIs409() {
        when(categories.existsBySlug("cafe")).thenReturn(true);

        assertThatThrownBy(() -> service.create("Café"))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.code()).isEqualTo("CONFLICT");
                    assertThat(e.getMessage()).isEqualTo("La categoría ya existe");
                });
        verify(categories, never()).save(any());
    }

    @Test
    void updateUnknownCategoryIs404() {
        when(categories.findById(9)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(9, "X"))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(e.code()).isEqualTo("NOT_FOUND");
                    assertThat(e.getMessage()).isEqualTo("Categoría no encontrada");
                });
    }

    @Test
    void updateToSlugOfAnotherCategoryIs409() {
        when(categories.findById(1)).thenReturn(Optional.of(category(1, "Té", "te")));
        when(categories.findBySlug("cafe")).thenReturn(Optional.of(category(2, "Café", "cafe")));

        assertThatThrownBy(() -> service.update(1, "Café"))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).isEqualTo("Ya existe una categoría con ese nombre");
                });
    }

    @Test
    void updateKeepingItsOwnSlugIsAllowed() {
        Category own = category(1, "Cafe", "cafe");
        when(categories.findById(1)).thenReturn(Optional.of(own));
        when(categories.findBySlug("cafe")).thenReturn(Optional.of(own));
        when(categories.save(any(Category.class))).thenAnswer(i -> i.getArgument(0));

        CategoryResponse updated = service.update(1, "Café");

        assertThat(updated.name()).isEqualTo("Café");
        assertThat(updated.slug()).isEqualTo("cafe");
    }
}
```

- [ ] **Step 2: Run to verify it fails**

Run: `./mvnw -q test -Dtest=CategoryServiceTest`
Expected: FAIL to compile (`CategoryService`, DTOs missing).

- [ ] **Step 3: Create the envelope and DTOs**

`shared/api/ApiResponse.java`:

```java
package com.alfredontdev.coffeevibes.shared.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Success envelope shared by every module: {"success":true,"data"?,"message"?,"pagination"?}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(boolean success, T data, String message, Pagination pagination) {

    public record Pagination(int page, int limit, long total, int totalPages) {}

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null, null);
    }

    public static <T> ApiResponse<T> ok(T data, String message) {
        return new ApiResponse<>(true, data, message, null);
    }

    public static <T> ApiResponse<T> page(T data, Pagination pagination) {
        return new ApiResponse<>(true, data, null, pagination);
    }

    public static ApiResponse<Void> message(String message) {
        return new ApiResponse<>(true, null, message, null);
    }
}
```

`catalog/dto/CategorySummary.java`:

```java
package com.alfredontdev.coffeevibes.catalog.dto;

public record CategorySummary(Integer id, String name, String slug) {}
```

`catalog/dto/ProductIdResponse.java`:

```java
package com.alfredontdev.coffeevibes.catalog.dto;

public record ProductIdResponse(Integer id) {}
```

`catalog/dto/CategoryResponse.java`:

```java
package com.alfredontdev.coffeevibes.catalog.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** `products` is present only in the list endpoint (active product ids), like Express. */
public record CategoryResponse(
        Integer id,
        String name,
        String slug,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<ProductIdResponse> products) {}
```

`catalog/dto/CategoryRequest.java`:

```java
package com.alfredontdev.coffeevibes.catalog.dto;

import jakarta.validation.constraints.NotBlank;

public record CategoryRequest(@NotBlank(message = "Nombre requerido") String name) {}
```

- [ ] **Step 4: Create the service**

`catalog/service/CategoryService.java`:

```java
package com.alfredontdev.coffeevibes.catalog.service;

import com.alfredontdev.coffeevibes.catalog.dto.CategoryResponse;
import com.alfredontdev.coffeevibes.catalog.dto.ProductIdResponse;
import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.repository.ActiveProductRef;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import java.text.Normalizer;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {

    private final CategoryRepository categories;
    private final ProductRepository products;

    public CategoryService(CategoryRepository categories, ProductRepository products) {
        this.categories = categories;
        this.products = products;
    }

    @Transactional(readOnly = true)
    public List<CategoryResponse> list() {
        Map<Integer, List<ProductIdResponse>> activeByCategory = products.findActiveRefs().stream()
                .collect(Collectors.groupingBy(ActiveProductRef::getCategoryId,
                        Collectors.mapping(r -> new ProductIdResponse(r.getId()), Collectors.toList())));
        return categories.findAll(Sort.by("name")).stream()
                .map(c -> new CategoryResponse(c.getId(), c.getName(), c.getSlug(),
                        activeByCategory.getOrDefault(c.getId(), List.of())))
                .toList();
    }

    @Transactional
    public CategoryResponse create(String name) {
        String slug = slugify(name);
        if (categories.existsBySlug(slug)) {
            throw new AppException(HttpStatus.CONFLICT, "CONFLICT", "La categoría ya existe");
        }
        return flat(categories.save(new Category(name, slug)));
    }

    @Transactional
    public CategoryResponse update(Integer id, String name) {
        Category category = categories.findById(id).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Categoría no encontrada"));
        String slug = slugify(name);
        categories.findBySlug(slug)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> {
                    throw new AppException(HttpStatus.CONFLICT, "CONFLICT", "Ya existe una categoría con ese nombre");
                });
        category.setName(name);
        category.setSlug(slug);
        return flat(categories.save(category));
    }

    /** Same rule as Express: lower-case, strip diacritics, non [a-z0-9] runs become "-", trim "-". */
    public static String slugify(String text) {
        String decomposed = Normalizer.normalize(text.toLowerCase(), Normalizer.Form.NFD);
        return decomposed
                .replaceAll("[\\u0300-\\u036f]", "")
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-|-$", "");
    }

    private static CategoryResponse flat(Category c) {
        return new CategoryResponse(c.getId(), c.getName(), c.getSlug(), null);
    }
}
```

- [ ] **Step 5: Run the unit test**

Run: `./mvnw -q test -Dtest=CategoryServiceTest`
Expected: PASS (7 tests).

- [ ] **Step 6: Write the failing e2e test**

`catalog/CategoryE2ETest.java`:

```java
package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
@Transactional
class CategoryE2ETest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;

    private String admin() { return "Bearer " + jwt.generateToken(1, "admin@x.com", "ADMIN"); }

    private String customer() { return "Bearer " + jwt.generateToken(2, "c@x.com", "CUSTOMER"); }

    @Test
    void listIsPublicOrderedByNameWithOnlyActiveProductIds() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        categories.save(category("Accesorios", "accesorios"));
        Product visible = products.save(product(cafe, "Visible", "grano", "10.00"));
        Product hidden = product(cafe, "Oculto", "grano", "9.00");
        hidden.setIsActive(false);
        products.save(hidden);

        mvc.perform(get("/categories"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data[0].name").value("Accesorios"))
            .andExpect(jsonPath("$.data[0].products").isEmpty())
            .andExpect(jsonPath("$.data[1].name").value("Café"))
            .andExpect(jsonPath("$.data[1].products.length()").value(1))
            .andExpect(jsonPath("$.data[1].products[0].id").value(visible.getId()));
    }

    @Test
    void createAsAdminReturns201WithSlugAndNoProductsKey() throws Exception {
        mvc.perform(post("/categories").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Café Molido\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Categoría creada"))
            .andExpect(jsonPath("$.data.slug").value("cafe-molido"))
            .andExpect(jsonPath("$.data.products").doesNotExist());
    }

    @Test
    void createWithoutTokenIs401() throws Exception {
        mvc.perform(post("/categories").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    void createAsCustomerIs403() throws Exception {
        mvc.perform(post("/categories").header("Authorization", customer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
    }

    @Test
    void createWithBlankNameIs400WithDetails() throws Exception {
        mvc.perform(post("/categories").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"  \"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.message").value("Datos inválidos"))
            .andExpect(jsonPath("$.error.details[0].field").value("name"))
            .andExpect(jsonPath("$.error.details[0].message").value("Nombre requerido"));
    }

    @Test
    void createDuplicateSlugIs409() throws Exception {
        categories.save(category("Café", "cafe"));

        mvc.perform(post("/categories").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"cafe\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("CONFLICT"))
            .andExpect(jsonPath("$.error.message").value("La categoría ya existe"));
    }

    @Test
    void updateRenamesAndRegeneratesSlug() throws Exception {
        Category c = categories.save(category("Cafe", "cafe"));

        mvc.perform(put("/categories/" + c.getId()).header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Té Verde\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.message").value("Categoría actualizada"))
            .andExpect(jsonPath("$.data.name").value("Té Verde"))
            .andExpect(jsonPath("$.data.slug").value("te-verde"));
    }

    @Test
    void updateUnknownIs404() throws Exception {
        mvc.perform(put("/categories/999999").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("NOT_FOUND"))
            .andExpect(jsonPath("$.error.message").value("Categoría no encontrada"));
    }

    @Test
    void updateToExistingNameIs409() throws Exception {
        categories.save(category("Café", "cafe"));
        Category te = categories.save(category("Té", "te"));

        mvc.perform(put("/categories/" + te.getId()).header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Café\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.message").value("Ya existe una categoría con ese nombre"));
    }

    @Test
    void nonNumericIdIs400() throws Exception {
        mvc.perform(put("/categories/abc").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }
}
```

- [ ] **Step 7: Run to verify it fails**

Run: `./mvnw -q test -Dtest=CategoryE2ETest`
Expected: FAIL (no controller → 404/401 instead of expected statuses).

- [ ] **Step 8: Create the controller**

`catalog/controller/CategoryController.java`:

```java
package com.alfredontdev.coffeevibes.catalog.controller;

import com.alfredontdev.coffeevibes.catalog.dto.CategoryRequest;
import com.alfredontdev.coffeevibes.catalog.dto.CategoryResponse;
import com.alfredontdev.coffeevibes.catalog.service.CategoryService;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/categories")
public class CategoryController {

    private final CategoryService service;

    public CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<CategoryResponse>> list() {
        return ApiResponse.ok(service.list());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CategoryResponse> create(@Valid @RequestBody CategoryRequest request) {
        return ApiResponse.ok(service.create(request.name()), "Categoría creada");
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CategoryResponse> update(@PathVariable Integer id, @Valid @RequestBody CategoryRequest request) {
        return ApiResponse.ok(service.update(id, request.name()), "Categoría actualizada");
    }
}
```

- [ ] **Step 9: Make catalog reads public**

In `shared/security/SecurityConfig.java` add the import `import org.springframework.http.HttpMethod;` and, inside `authorizeHttpRequests`, insert the new matcher before `.anyRequest()`:

```java
            .authorizeHttpRequests(a -> a
                .requestMatchers("/health", "/api-docs", "/api-docs/**", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/products", "/products/**", "/categories", "/categories/**").permitAll()
                .anyRequest().authenticated())
```

- [ ] **Step 10: Run to verify it passes**

Run: `./mvnw -q test -Dtest="CategoryE2ETest,CategoryServiceTest"`
Expected: PASS.

- [ ] **Step 11: Run the whole suite**

Run: `./mvnw -q test`
Expected: BUILD SUCCESS.

- [ ] **Step 12: Commit**

```bash
git add app/backend/src
git commit -m "feat(catalog): add category endpoints and public catalog reads"
```

---

### Task 4: Product reads (list, detail)

**Files (main, under `app/backend/src/main/java/com/alfredontdev/coffeevibes/`):**
- Create: `catalog/dto/{SizeResponse,ModifierResponse,ProductResponse,ProductPage}.java`
- Create: `catalog/mapper/ProductMapper.java`
- Create: `catalog/service/ProductService.java`, `catalog/controller/ProductController.java`
- Test: `catalog/ProductServiceTest.java`, `catalog/ProductReadE2ETest.java`

**Interfaces:**
- Consumes: `Product`, `ProductSize`, `ProductModifier`, `ProductRepository`, `ProductSpecifications.active(...)`, `CategoryRepository` (Task 2); `ApiResponse`, `CategorySummary` (Task 3); `AppException`.
- Produces:
  - `SizeResponse(Integer id, Integer productId, Size size, BigDecimal price)`, `ModifierResponse(Integer id, Integer productId, String name, BigDecimal extraPrice)`; decimals serialize as strings.
  - `ProductResponse(Integer id, String name, String description, String imageUrl, Integer categoryId, String productType, Boolean hasSizes, BigDecimal basePrice, Integer stock, Boolean isActive, Instant createdAt, Instant updatedAt, CategorySummary category, List<SizeResponse> sizes, List<ModifierResponse> modifiers)`; `category`/`sizes`/`modifiers` omitted when null; scalar nulls stay `null`.
  - `ProductPage(List<ProductResponse> items, ApiResponse.Pagination pagination)`.
  - `ProductMapper`: `ProductResponse toResponse(Product)` (with relations), `ProductResponse toFlatResponse(Product)` (relations null).
  - `ProductService(ProductRepository, CategoryRepository, ProductMapper)`: `ProductPage list(Integer categoryId, String productType, Integer page, Integer limit)`, `ProductResponse get(Integer id)`.
  - `ProductController` mapped at `/products` with `GET ""` and `GET "/{id}"`.

- [ ] **Step 1: Write the failing unit test**

`catalog/ProductServiceTest.java` (later tasks append tests to this class):

```java
package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.catalog.dto.ProductPage;
import com.alfredontdev.coffeevibes.catalog.dto.ProductResponse;
import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.mapper.ProductMapper;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.catalog.service.ProductService;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock ProductRepository products;
    @Mock CategoryRepository categories;
    ProductService service;

    @BeforeEach
    void setUp() {
        service = new ProductService(products, categories, new ProductMapper());
    }

    private static Product savedProduct(int id, boolean active) {
        Category c = category("Café", "cafe");
        c.setId(1);
        Product p = product(c, "Latte", "bebida", "4.5");
        p.setId(id);
        p.setIsActive(active);
        return p;
    }

    @SuppressWarnings("unchecked")
    private Pageable listAndCapturePageable(Integer page, Integer limit) {
        when(products.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 1), 0));
        service.list(null, null, page, limit);
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(products).findAll(any(Specification.class), captor.capture());
        return captor.getValue();
    }

    @Test
    void listDefaultsToPageOneLimitTwenty() {
        Pageable pageable = listAndCapturePageable(null, null);

        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(20);
        assertThat(pageable.getSort().toString()).isEqualTo("createdAt: DESC,id: DESC");
    }

    @Test
    void listClampsInvalidPageAndLimit() {
        Pageable pageable = listAndCapturePageable(0, -5);

        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(20);
    }

    @Test
    void listCapsLimitAtOneHundred() {
        Pageable pageable = listAndCapturePageable(3, 500);

        assertThat(pageable.getPageNumber()).isEqualTo(2);
        assertThat(pageable.getPageSize()).isEqualTo(100);
    }

    @Test
    @SuppressWarnings("unchecked")
    void listReturnsPaginationMetadata() {
        Page<Product> page = new PageImpl<>(List.of(savedProduct(1, true)), PageRequest.of(1, 1), 3);
        when(products.findAll(any(Specification.class), any(Pageable.class))).thenReturn(page);

        ProductPage result = service.list(null, null, 2, 1);

        assertThat(result.items()).hasSize(1);
        assertThat(result.pagination().page()).isEqualTo(2);
        assertThat(result.pagination().limit()).isEqualTo(1);
        assertThat(result.pagination().total()).isEqualTo(3);
        assertThat(result.pagination().totalPages()).isEqualTo(3);
    }

    @Test
    void getReturnsActiveProductWithRelations() {
        when(products.findDetailedById(5)).thenReturn(Optional.of(savedProduct(5, true)));

        ProductResponse response = service.get(5);

        assertThat(response.id()).isEqualTo(5);
        assertThat(response.category().slug()).isEqualTo("cafe");
        assertThat(response.sizes()).isEmpty();
        assertThat(response.modifiers()).isEmpty();
        assertThat(response.basePrice()).hasToString("4.50");
    }

    @Test
    void getInactiveProductIs404() {
        when(products.findDetailedById(5)).thenReturn(Optional.of(savedProduct(5, false)));

        assertThatThrownBy(() -> service.get(5))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(e.code()).isEqualTo("NOT_FOUND");
                    assertThat(e.getMessage()).isEqualTo("Producto no encontrado");
                });
    }

    @Test
    void getUnknownProductIs404() {
        when(products.findDetailedById(9)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(9)).isInstanceOf(AppException.class);
    }
}
```

- [ ] **Step 2: Run to verify it fails**

Run: `./mvnw -q test -Dtest=ProductServiceTest`
Expected: FAIL to compile (`ProductService`, `ProductMapper`, `ProductPage` missing).

- [ ] **Step 3: Create the response DTOs**

`catalog/dto/SizeResponse.java`:

```java
package com.alfredontdev.coffeevibes.catalog.dto;

import com.alfredontdev.coffeevibes.catalog.entity.Size;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;

public record SizeResponse(
        Integer id,
        Integer productId,
        Size size,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal price) {}
```

`catalog/dto/ModifierResponse.java`:

```java
package com.alfredontdev.coffeevibes.catalog.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;

public record ModifierResponse(
        Integer id,
        Integer productId,
        String name,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal extraPrice) {}
```

`catalog/dto/ProductResponse.java`:

```java
package com.alfredontdev.coffeevibes.catalog.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Same shape as the Express/Prisma JSON. Scalar nulls (description, imageUrl) stay `null`;
 * the relations are omitted when they were not loaded (PATCH stock, DELETE).
 */
public record ProductResponse(
        Integer id,
        String name,
        String description,
        String imageUrl,
        Integer categoryId,
        String productType,
        Boolean hasSizes,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal basePrice,
        Integer stock,
        Boolean isActive,
        Instant createdAt,
        Instant updatedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) CategorySummary category,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<SizeResponse> sizes,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<ModifierResponse> modifiers) {}
```

`catalog/dto/ProductPage.java`:

```java
package com.alfredontdev.coffeevibes.catalog.dto;

import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import java.util.List;

public record ProductPage(List<ProductResponse> items, ApiResponse.Pagination pagination) {}
```

- [ ] **Step 4: Create the mapper**

`catalog/mapper/ProductMapper.java`:

```java
package com.alfredontdev.coffeevibes.catalog.mapper;

import com.alfredontdev.coffeevibes.catalog.dto.CategorySummary;
import com.alfredontdev.coffeevibes.catalog.dto.ModifierResponse;
import com.alfredontdev.coffeevibes.catalog.dto.ProductResponse;
import com.alfredontdev.coffeevibes.catalog.dto.SizeResponse;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class ProductMapper {

    /** Full shape: category, sizes and modifiers. Call inside a transaction (lazy collections). */
    public ProductResponse toResponse(Product p) {
        CategorySummary category = new CategorySummary(
                p.getCategory().getId(), p.getCategory().getName(), p.getCategory().getSlug());
        List<SizeResponse> sizes = p.getSizes().stream()
                .map(s -> new SizeResponse(s.getId(), p.getId(), s.getSize(), money(s.getPrice())))
                .toList();
        List<ModifierResponse> modifiers = p.getModifiers().stream()
                .map(m -> new ModifierResponse(m.getId(), p.getId(), m.getName(), money(m.getExtraPrice())))
                .toList();
        return build(p, category, sizes, modifiers);
    }

    /** Scalar shape (Express returns this from PATCH stock / soft delete, which do not `include`). */
    public ProductResponse toFlatResponse(Product p) {
        return build(p, null, null, null);
    }

    private ProductResponse build(Product p, CategorySummary category,
                                  List<SizeResponse> sizes, List<ModifierResponse> modifiers) {
        return new ProductResponse(
                p.getId(), p.getName(), p.getDescription(), p.getImageUrl(),
                p.getCategory().getId(), p.getProductType(), p.getHasSizes(),
                money(p.getBasePrice()), p.getStock(), p.getIsActive(),
                instant(p.getCreatedAt()), instant(p.getUpdatedAt()),
                category, sizes, modifiers);
    }

    private static BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    private static Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
```

- [ ] **Step 5: Create the service (reads)**

`catalog/service/ProductService.java`:

```java
package com.alfredontdev.coffeevibes.catalog.service;

import com.alfredontdev.coffeevibes.catalog.dto.ProductPage;
import com.alfredontdev.coffeevibes.catalog.dto.ProductResponse;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.mapper.ProductMapper;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductSpecifications;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductService {

    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 100;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final ProductRepository products;
    private final CategoryRepository categories;
    private final ProductMapper mapper;

    public ProductService(ProductRepository products, CategoryRepository categories, ProductMapper mapper) {
        this.products = products;
        this.categories = categories;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public ProductPage list(Integer categoryId, String productType, Integer page, Integer limit) {
        int pageNumber = (page == null || page < 1) ? 1 : page;
        int pageSize = (limit == null || limit < 1) ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
        Page<Product> result = products.findAll(
                ProductSpecifications.active(categoryId, productType),
                PageRequest.of(pageNumber - 1, pageSize, NEWEST_FIRST));
        return new ProductPage(
                result.getContent().stream().map(mapper::toResponse).toList(),
                new ApiResponse.Pagination(pageNumber, pageSize, result.getTotalElements(), result.getTotalPages()));
    }

    @Transactional(readOnly = true)
    public ProductResponse get(Integer id) {
        Product product = products.findDetailedById(id)
                .filter(Product::getIsActive)
                .orElseThrow(ProductService::notFound);
        return mapper.toResponse(product);
    }

    static AppException notFound() {
        return new AppException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Producto no encontrado");
    }
}
```

`categories` is unused until Task 5; leave the field in the constructor (the test already passes it).

- [ ] **Step 6: Run the unit test**

Run: `./mvnw -q test -Dtest=ProductServiceTest`
Expected: PASS (7 tests).

- [ ] **Step 7: Write the failing e2e test**

`catalog/ProductReadE2ETest.java`:

```java
package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.entity.ProductModifier;
import com.alfredontdev.coffeevibes.catalog.entity.ProductSize;
import com.alfredontdev.coffeevibes.catalog.entity.Size;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
@Transactional
class ProductReadE2ETest {

    @Autowired MockMvc mvc;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;
    @Autowired EntityManager em;

    @Test
    void listIsPublicActiveOnlyNewestFirstWithPagination() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        products.save(product(cafe, "Primero", "grano", "10.00"));
        products.save(product(cafe, "Segundo", "grano", "11.00"));
        Product hidden = product(cafe, "Oculto", "grano", "12.00");
        hidden.setIsActive(false);
        products.save(hidden);

        mvc.perform(get("/products"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.length()").value(2))
            .andExpect(jsonPath("$.data[0].name").value("Segundo"))
            .andExpect(jsonPath("$.data[1].name").value("Primero"))
            .andExpect(jsonPath("$.data[0].category.slug").value("cafe"))
            .andExpect(jsonPath("$.pagination.page").value(1))
            .andExpect(jsonPath("$.pagination.limit").value(20))
            .andExpect(jsonPath("$.pagination.total").value(2))
            .andExpect(jsonPath("$.pagination.totalPages").value(1));
    }

    @Test
    void listFiltersByCategoryAndProductType() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        Category acc = categories.save(category("Accesorios", "accesorios"));
        products.save(product(cafe, "Grano", "grano", "10.00"));
        products.save(product(cafe, "Molido", "molido", "10.00"));
        products.save(product(acc, "Taza", "accesorio", "5.00"));

        mvc.perform(get("/products").param("categoryId", String.valueOf(cafe.getId())).param("productType", "molido"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(1))
            .andExpect(jsonPath("$.data[0].name").value("Molido"));
    }

    @Test
    void listPaginates() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        for (int i = 1; i <= 3; i++) {
            products.save(product(cafe, "P" + i, "grano", "1.00"));
        }

        mvc.perform(get("/products").param("page", "2").param("limit", "2"))
            .andExpect(jsonPath("$.data.length()").value(1))
            .andExpect(jsonPath("$.pagination.page").value(2))
            .andExpect(jsonPath("$.pagination.limit").value(2))
            .andExpect(jsonPath("$.pagination.total").value(3))
            .andExpect(jsonPath("$.pagination.totalPages").value(2));
    }

    @Test
    void listWithNonNumericCategoryIdIs400() throws Exception {
        mvc.perform(get("/products").param("categoryId", "abc"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.details[0].field").value("categoryId"));
    }

    @Test
    void detailIncludesCategorySizesAndModifiers() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        Product latte = product(cafe, "Latte", "bebida", "4.5");
        latte.setHasSizes(true);
        latte.setDescription("Con leche");
        products.save(latte);
        em.persist(new ProductSize(latte, Size.SMALL, new BigDecimal("3.5")));
        em.persist(new ProductModifier(latte, "Extra shot", new BigDecimal("0.8")));
        em.flush();
        em.clear();

        mvc.perform(get("/products/" + latte.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.name").value("Latte"))
            .andExpect(jsonPath("$.data.hasSizes").value(true))
            .andExpect(jsonPath("$.data.basePrice").value("4.50"))
            .andExpect(jsonPath("$.data.category.name").value("Café"))
            .andExpect(jsonPath("$.data.sizes[0].size").value("SMALL"))
            .andExpect(jsonPath("$.data.sizes[0].price").value("3.50"))
            .andExpect(jsonPath("$.data.sizes[0].productId").value(latte.getId()))
            .andExpect(jsonPath("$.data.modifiers[0].name").value("Extra shot"))
            .andExpect(jsonPath("$.data.modifiers[0].extraPrice").value("0.80"));
    }

    @Test
    void detailOfUnknownProductIs404() throws Exception {
        mvc.perform(get("/products/999999"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("NOT_FOUND"))
            .andExpect(jsonPath("$.error.message").value("Producto no encontrado"));
    }

    @Test
    void detailOfInactiveProductIs404() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        Product hidden = product(cafe, "Oculto", "grano", "12.00");
        hidden.setIsActive(false);
        products.save(hidden);

        mvc.perform(get("/products/" + hidden.getId()))
            .andExpect(status().isNotFound());
    }

    @Test
    void detailWithNonNumericIdIs400() throws Exception {
        mvc.perform(get("/products/abc"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.details[0].field").value("id"));
    }
}
```

- [ ] **Step 8: Run to verify it fails**

Run: `./mvnw -q test -Dtest=ProductReadE2ETest`
Expected: FAIL (no controller yet).

- [ ] **Step 9: Create the controller (reads)**

`catalog/controller/ProductController.java`:

```java
package com.alfredontdev.coffeevibes.catalog.controller;

import com.alfredontdev.coffeevibes.catalog.dto.ProductPage;
import com.alfredontdev.coffeevibes.catalog.dto.ProductResponse;
import com.alfredontdev.coffeevibes.catalog.service.ProductService;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/products")
public class ProductController {

    private final ProductService service;

    public ProductController(ProductService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<ProductResponse>> list(
            @RequestParam(required = false) Integer categoryId,
            @RequestParam(required = false) String productType,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer limit) {
        ProductPage result = service.list(categoryId, productType, page, limit);
        return ApiResponse.page(result.items(), result.pagination());
    }

    @GetMapping("/{id}")
    public ApiResponse<ProductResponse> get(@PathVariable Integer id) {
        return ApiResponse.ok(service.get(id));
    }
}
```

- [ ] **Step 10: Run to verify it passes**

Run: `./mvnw -q test -Dtest="ProductReadE2ETest,ProductServiceTest"`
Expected: PASS.

Likely snag: if `$.data.isActive`-style keys later come out as `active`, Jackson is mangling `isActive`; the contract test in Task 6 pins this. If you see it here, annotate the record components with `@JsonProperty("isActive")` / `@JsonProperty("hasSizes")` and keep going.

- [ ] **Step 11: Run the whole suite**

Run: `./mvnw -q test`
Expected: BUILD SUCCESS.

- [ ] **Step 12: Commit**

```bash
git add app/backend/src
git commit -m "feat(catalog): add product list and detail endpoints"
```

---

### Task 5: Product writes (create, update, stock, soft delete)

**Files (main, under `app/backend/src/main/java/com/alfredontdev/coffeevibes/`):**
- Create: `catalog/dto/{CreateProductRequest,UpdateProductRequest,StockRequest}.java`
- Modify: `catalog/service/ProductService.java`, `catalog/controller/ProductController.java`
- Test: modify `catalog/ProductServiceTest.java`; create `catalog/ProductWriteE2ETest.java`

**Interfaces:**
- Consumes: everything from Tasks 2–4. `ProductService.notFound()` (package-private static, same package).
- Produces:
  - `CreateProductRequest(String name, String description, String imageUrl, Integer categoryId, String productType, Boolean hasSizes, BigDecimal basePrice, Integer stock)`.
  - `UpdateProductRequest` — same fields, all optional.
  - `StockRequest(Integer stock)`.
  - `ProductService`: `ProductResponse create(CreateProductRequest)`, `ProductResponse update(Integer, UpdateProductRequest)`, `ProductResponse updateStock(Integer, Integer)`, `void delete(Integer)`.
  - Endpoints (ADMIN): `POST /products` 201 "Producto creado"; `PUT /products/{id}` "Producto actualizado"; `PATCH /products/{id}/stock` "Stock actualizado"; `DELETE /products/{id}` "Producto eliminado" (no `data`).

- [ ] **Step 1: Add failing unit tests**

Append these tests inside `ProductServiceTest` (add the extra imports shown: `CreateProductRequest`, `UpdateProductRequest`, `java.math.BigDecimal`, `static org.mockito.Mockito.never`):

```java
    @Test
    void createAppliesDefaultsAndReturnsFullResponse() {
        Category cafe = category("Café", "cafe");
        cafe.setId(1);
        when(categories.findById(1)).thenReturn(Optional.of(cafe));
        when(products.save(any(Product.class))).thenAnswer(i -> {
            Product p = i.getArgument(0);
            p.setId(7);
            return p;
        });

        ProductResponse created = service.create(new CreateProductRequest(
                "Latte", null, null, 1, "bebida", null, new BigDecimal("4.5"), null));

        assertThat(created.id()).isEqualTo(7);
        assertThat(created.hasSizes()).isFalse();
        assertThat(created.stock()).isZero();
        assertThat(created.isActive()).isTrue();
        assertThat(created.basePrice()).hasToString("4.50");
        assertThat(created.category().slug()).isEqualTo("cafe");
        assertThat(created.sizes()).isEmpty();
    }

    @Test
    void createWithUnknownCategoryIs404() {
        when(categories.findById(99)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(new CreateProductRequest(
                "Latte", null, null, 99, "bebida", null, new BigDecimal("4.5"), null)))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo("Categoría no encontrada");
                });
        verify(products, never()).save(any());
    }

    @Test
    void updateChangesOnlyProvidedFields() {
        Product existing = savedProduct(5, true);
        when(products.findDetailedById(5)).thenReturn(Optional.of(existing));

        ProductResponse updated = service.update(5, new UpdateProductRequest(
                "Latte grande", null, null, null, null, null, new BigDecimal("5"), null));

        assertThat(updated.name()).isEqualTo("Latte grande");
        assertThat(updated.basePrice()).hasToString("5.00");
        assertThat(updated.productType()).isEqualTo("bebida");
        assertThat(existing.getCategory().getSlug()).isEqualTo("cafe");
    }

    @Test
    void updateCanMoveProductToAnotherCategory() {
        Product existing = savedProduct(5, true);
        Category te = category("Té", "te");
        te.setId(2);
        when(products.findDetailedById(5)).thenReturn(Optional.of(existing));
        when(categories.findById(2)).thenReturn(Optional.of(te));

        ProductResponse updated = service.update(5, new UpdateProductRequest(
                null, null, null, 2, null, null, null, null));

        assertThat(updated.categoryId()).isEqualTo(2);
        assertThat(updated.category().slug()).isEqualTo("te");
    }

    @Test
    void updateUnknownProductIs404() {
        when(products.findDetailedById(9)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(9, new UpdateProductRequest(
                "X", null, null, null, null, null, null, null)))
                .isInstanceOf(AppException.class);
    }

    @Test
    void updateDoesNotRequireTheProductToBeActive() {
        when(products.findDetailedById(5)).thenReturn(Optional.of(savedProduct(5, false)));

        ProductResponse updated = service.update(5, new UpdateProductRequest(
                "Renombrado", null, null, null, null, null, null, null));

        assertThat(updated.name()).isEqualTo("Renombrado");
    }

    @Test
    void updateStockReturnsFlatProduct() {
        Product existing = savedProduct(5, true);
        when(products.findDetailedById(5)).thenReturn(Optional.of(existing));

        ProductResponse result = service.updateStock(5, 12);

        assertThat(result.stock()).isEqualTo(12);
        assertThat(result.category()).isNull();
        assertThat(result.sizes()).isNull();
        assertThat(result.modifiers()).isNull();
    }

    @Test
    void deleteSoftDeletesTheProduct() {
        Product existing = savedProduct(5, true);
        when(products.findDetailedById(5)).thenReturn(Optional.of(existing));

        service.delete(5);

        assertThat(existing.getIsActive()).isFalse();
    }

    @Test
    void deleteUnknownProductIs404() {
        when(products.findDetailedById(9)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(9)).isInstanceOf(AppException.class);
    }
```

- [ ] **Step 2: Run to verify it fails**

Run: `./mvnw -q test -Dtest=ProductServiceTest`
Expected: FAIL to compile (`CreateProductRequest`, `UpdateProductRequest`, `service.create/update/updateStock/delete` missing).

- [ ] **Step 3: Create the request DTOs**

`catalog/dto/CreateProductRequest.java`:

```java
package com.alfredontdev.coffeevibes.catalog.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** Only the fields the frontend sends. Sizes, modifiers and isActive are not writable through the API. */
public record CreateProductRequest(
        @NotBlank(message = "Nombre requerido") String name,
        String description,
        String imageUrl,
        @NotNull(message = "Categoría requerida") Integer categoryId,
        @NotBlank(message = "Tipo de producto requerido") String productType,
        Boolean hasSizes,
        @NotNull(message = "Precio base requerido")
        @Digits(integer = 8, fraction = 2, message = "Precio base requerido") BigDecimal basePrice,
        @Min(value = 0, message = "Stock debe ser entero >= 0") Integer stock) {}
```

`catalog/dto/UpdateProductRequest.java`:

```java
package com.alfredontdev.coffeevibes.catalog.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;

/** Partial update: a null field means "no change". */
public record UpdateProductRequest(
        @Pattern(regexp = ".*\\S.*", message = "Nombre no puede estar vacío") String name,
        String description,
        String imageUrl,
        Integer categoryId,
        String productType,
        Boolean hasSizes,
        @Digits(integer = 8, fraction = 2, message = "Precio debe ser decimal") BigDecimal basePrice,
        @Min(value = 0, message = "Stock debe ser entero >= 0") Integer stock) {}
```

`catalog/dto/StockRequest.java`:

```java
package com.alfredontdev.coffeevibes.catalog.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record StockRequest(
        @NotNull(message = "Stock debe ser entero >= 0")
        @Min(value = 0, message = "Stock debe ser entero >= 0") Integer stock) {}
```

- [ ] **Step 4: Add the write methods to `ProductService`**

Add these imports to `ProductService.java`: `com.alfredontdev.coffeevibes.catalog.dto.CreateProductRequest`, `com.alfredontdev.coffeevibes.catalog.dto.UpdateProductRequest`, `com.alfredontdev.coffeevibes.catalog.entity.Category`. Add the methods inside the class:

```java
    @Transactional
    public ProductResponse create(CreateProductRequest request) {
        Product product = new Product();
        product.setName(request.name());
        product.setDescription(request.description());
        product.setImageUrl(request.imageUrl());
        product.setCategory(findCategory(request.categoryId()));
        product.setProductType(request.productType());
        product.setHasSizes(Boolean.TRUE.equals(request.hasSizes()));
        product.setBasePrice(request.basePrice());
        product.setStock(request.stock() == null ? 0 : request.stock());
        product.setIsActive(true);
        return mapper.toResponse(products.save(product));
    }

    @Transactional
    public ProductResponse update(Integer id, UpdateProductRequest request) {
        Product product = products.findDetailedById(id).orElseThrow(ProductService::notFound);
        if (request.name() != null) product.setName(request.name());
        if (request.description() != null) product.setDescription(request.description());
        if (request.imageUrl() != null) product.setImageUrl(request.imageUrl());
        if (request.categoryId() != null) product.setCategory(findCategory(request.categoryId()));
        if (request.productType() != null) product.setProductType(request.productType());
        if (request.hasSizes() != null) product.setHasSizes(request.hasSizes());
        if (request.basePrice() != null) product.setBasePrice(request.basePrice());
        if (request.stock() != null) product.setStock(request.stock());
        return mapper.toResponse(product);
    }

    @Transactional
    public ProductResponse updateStock(Integer id, Integer stock) {
        Product product = products.findDetailedById(id).orElseThrow(ProductService::notFound);
        product.setStock(stock);
        return mapper.toFlatResponse(product);
    }

    /** Soft delete: Express only checks the product exists, not that it is active. */
    @Transactional
    public void delete(Integer id) {
        Product product = products.findDetailedById(id).orElseThrow(ProductService::notFound);
        product.setIsActive(false);
    }

    private Category findCategory(Integer id) {
        return categories.findById(id).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Categoría no encontrada"));
    }
```

- [ ] **Step 5: Run the unit tests**

Run: `./mvnw -q test -Dtest=ProductServiceTest`
Expected: PASS (15 tests).

- [ ] **Step 6: Write the failing e2e test**

`catalog/ProductWriteE2ETest.java`:

```java
package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
@Transactional
class ProductWriteE2ETest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;

    Category cafe;

    @BeforeEach
    void setUp() {
        cafe = categories.save(category("Café", "cafe"));
    }

    private MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder request, String body) {
        return request.header("Authorization", "Bearer " + jwt.generateToken(1, "admin@x.com", "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private String createBody(String name, Object categoryId, String basePrice) {
        return """
                {"name":"%s","categoryId":%s,"productType":"bebida","basePrice":%s}
                """.formatted(name, categoryId, basePrice);
    }

    @Test
    void createReturns201WithDefaultsAndRelations() throws Exception {
        mvc.perform(asAdmin(post("/products"), createBody("Latte", cafe.getId(), "\"4.5\"")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Producto creado"))
            .andExpect(jsonPath("$.data.name").value("Latte"))
            .andExpect(jsonPath("$.data.basePrice").value("4.50"))
            .andExpect(jsonPath("$.data.hasSizes").value(false))
            .andExpect(jsonPath("$.data.stock").value(0))
            .andExpect(jsonPath("$.data.isActive").value(true))
            .andExpect(jsonPath("$.data.category.slug").value("cafe"))
            .andExpect(jsonPath("$.data.sizes").isEmpty())
            .andExpect(jsonPath("$.data.modifiers").isEmpty());
    }

    @Test
    void createAcceptsNumericPrice() throws Exception {
        mvc.perform(asAdmin(post("/products"), createBody("Latte", cafe.getId(), "4.5")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.basePrice").value("4.50"));
    }

    @Test
    void createWithMissingFieldsIs400ListingEveryField() throws Exception {
        mvc.perform(asAdmin(post("/products"), "{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.message").value("Datos inválidos"))
            .andExpect(jsonPath("$.error.details[?(@.field=='name')].message").value("Nombre requerido"))
            .andExpect(jsonPath("$.error.details[?(@.field=='categoryId')].message").value("Categoría requerida"))
            .andExpect(jsonPath("$.error.details[?(@.field=='productType')].message").value("Tipo de producto requerido"))
            .andExpect(jsonPath("$.error.details[?(@.field=='basePrice')].message").value("Precio base requerido"));
    }

    @Test
    void createWithNegativeStockIs400() throws Exception {
        String body = """
                {"name":"X","categoryId":%d,"productType":"grano","basePrice":1,"stock":-1}
                """.formatted(cafe.getId());

        mvc.perform(asAdmin(post("/products"), body))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.details[0].field").value("stock"))
            .andExpect(jsonPath("$.error.details[0].message").value("Stock debe ser entero >= 0"));
    }

    @Test
    void createWithUnknownCategoryIs404() throws Exception {
        mvc.perform(asAdmin(post("/products"), createBody("Latte", 999999, "4.5")))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.message").value("Categoría no encontrada"));
    }

    @Test
    void createIgnoresClientSuppliedIsActive() throws Exception {
        String body = """
                {"name":"X","categoryId":%d,"productType":"grano","basePrice":1,"isActive":false}
                """.formatted(cafe.getId());

        mvc.perform(asAdmin(post("/products"), body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.isActive").value(true));
    }

    @Test
    void updateChangesProvidedFieldsOnly() throws Exception {
        Product p = products.save(product(cafe, "Latte", "bebida", "4.50"));

        mvc.perform(asAdmin(put("/products/" + p.getId()), "{\"name\":\"Latte grande\",\"basePrice\":5}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.message").value("Producto actualizado"))
            .andExpect(jsonPath("$.data.name").value("Latte grande"))
            .andExpect(jsonPath("$.data.basePrice").value("5.00"))
            .andExpect(jsonPath("$.data.productType").value("bebida"))
            .andExpect(jsonPath("$.data.category.slug").value("cafe"));
    }

    @Test
    void updateWithBlankNameIs400() throws Exception {
        Product p = products.save(product(cafe, "Latte", "bebida", "4.50"));

        mvc.perform(asAdmin(put("/products/" + p.getId()), "{\"name\":\" \"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.details[0].field").value("name"))
            .andExpect(jsonPath("$.error.details[0].message").value("Nombre no puede estar vacío"));
    }

    @Test
    void updateUnknownProductIs404() throws Exception {
        mvc.perform(asAdmin(put("/products/999999"), "{\"name\":\"X\"}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.message").value("Producto no encontrado"));
    }

    @Test
    void patchStockReturnsFlatProduct() throws Exception {
        Product p = products.save(product(cafe, "Latte", "bebida", "4.50"));

        mvc.perform(asAdmin(patch("/products/" + p.getId() + "/stock"), "{\"stock\":25}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.message").value("Stock actualizado"))
            .andExpect(jsonPath("$.data.stock").value(25))
            .andExpect(jsonPath("$.data.category").doesNotExist())
            .andExpect(jsonPath("$.data.sizes").doesNotExist())
            .andExpect(jsonPath("$.data.modifiers").doesNotExist());
    }

    @Test
    void patchStockWithNegativeOrMissingValueIs400() throws Exception {
        Product p = products.save(product(cafe, "Latte", "bebida", "4.50"));

        mvc.perform(asAdmin(patch("/products/" + p.getId() + "/stock"), "{\"stock\":-3}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.details[0].message").value("Stock debe ser entero >= 0"));
        mvc.perform(asAdmin(patch("/products/" + p.getId() + "/stock"), "{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.details[0].message").value("Stock debe ser entero >= 0"));
    }

    @Test
    void patchStockOfUnknownProductIs404() throws Exception {
        mvc.perform(asAdmin(patch("/products/999999/stock"), "{\"stock\":1}"))
            .andExpect(status().isNotFound());
    }

    @Test
    void deleteSoftDeletesAndHidesTheProduct() throws Exception {
        Product p = products.save(product(cafe, "Latte", "bebida", "4.50"));

        mvc.perform(asAdmin(delete("/products/" + p.getId()), ""))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Producto eliminado"))
            .andExpect(jsonPath("$.data").doesNotExist());

        mvc.perform(get("/products/" + p.getId())).andExpect(status().isNotFound());
        mvc.perform(get("/products")).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void deleteUnknownProductIs404() throws Exception {
        mvc.perform(asAdmin(delete("/products/999999"), ""))
            .andExpect(status().isNotFound());
    }
}
```

- [ ] **Step 7: Run to verify it fails**

Run: `./mvnw -q test -Dtest=ProductWriteE2ETest`
Expected: FAIL (405 Method Not Allowed → mapped to a different status than expected; no write endpoints yet).

- [ ] **Step 8: Add the write endpoints to `ProductController`**

Add these imports: `CreateProductRequest`, `UpdateProductRequest`, `StockRequest` (from `catalog.dto`), `jakarta.validation.Valid`, `org.springframework.http.HttpStatus`, `org.springframework.security.access.prepost.PreAuthorize`, and `DeleteMapping`, `PatchMapping`, `PostMapping`, `PutMapping`, `RequestBody`, `ResponseStatus` from `org.springframework.web.bind.annotation`. Add inside the class:

```java
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductResponse> create(@Valid @RequestBody CreateProductRequest request) {
        return ApiResponse.ok(service.create(request), "Producto creado");
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductResponse> update(@PathVariable Integer id,
                                               @Valid @RequestBody UpdateProductRequest request) {
        return ApiResponse.ok(service.update(id, request), "Producto actualizado");
    }

    @PatchMapping("/{id}/stock")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductResponse> updateStock(@PathVariable Integer id,
                                                    @Valid @RequestBody StockRequest request) {
        return ApiResponse.ok(service.updateStock(id, request.stock()), "Stock actualizado");
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> delete(@PathVariable Integer id) {
        service.delete(id);
        return ApiResponse.message("Producto eliminado");
    }
```

- [ ] **Step 9: Run to verify it passes**

Run: `./mvnw -q test -Dtest="ProductWriteE2ETest,ProductServiceTest"`
Expected: PASS.

Possible snag: Jackson 3 may reject `"basePrice":"4.5"` (string into `BigDecimal`) if scalar coercion is disabled. If `createReturns201WithDefaultsAndRelations` fails with a 400 `BAD_REQUEST`, set `spring.jackson.mapper.allow-coercion-of-scalars: true` (or the Jackson 3 equivalent) in `application.yml` — the frontend sends `basePrice: string | number`, so both must work.

- [ ] **Step 10: Run the whole suite**

Run: `./mvnw -q test`
Expected: BUILD SUCCESS.

- [ ] **Step 11: Commit**

```bash
git add app/backend/src
git commit -m "feat(catalog): add product create, update, stock and soft delete endpoints"
```

---

### Task 6: Security matrix and JSON contract

**Files:**
- Test (create): `app/backend/src/test/java/com/alfredontdev/coffeevibes/catalog/CatalogContractE2ETest.java`
- Modify (only if a test below fails): the main file that the failure points to.

**Interfaces:**
- Consumes: all endpoints from Tasks 3–5, `JwtService`, `CatalogFixtures`.
- Produces: regression tests that pin the access matrix (anonymous / customer / admin per endpoint), the exact JSON key set and formats, and the OpenAPI exposure of the new paths.

This task is a verification gate. The tests should already pass; any failure is a real defect to fix in the code it points to (not in the test).

- [ ] **Step 1: Write the tests**

`catalog/CatalogContractE2ETest.java`:

```java
package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
@Transactional
class CatalogContractE2ETest {

    record Endpoint(HttpMethod method, String path, String body) {
        @Override public String toString() { return method + " " + path; }
    }

    private static final String NEW_PRODUCT = "{\"name\":\"x\",\"categoryId\":1,\"productType\":\"t\",\"basePrice\":1}";

    /** Endpoints that answer 404 for an admin because the ids/categories do not exist. */
    static Stream<Endpoint> adminNotFoundEndpoints() {
        return Stream.of(
                new Endpoint(HttpMethod.POST, "/products", NEW_PRODUCT),
                new Endpoint(HttpMethod.PUT, "/products/1", "{\"name\":\"x\"}"),
                new Endpoint(HttpMethod.PATCH, "/products/1/stock", "{\"stock\":1}"),
                new Endpoint(HttpMethod.DELETE, "/products/1", null),
                new Endpoint(HttpMethod.PUT, "/categories/1", "{\"name\":\"x\"}"));
    }

    static Stream<Endpoint> writeEndpoints() {
        return Stream.concat(adminNotFoundEndpoints(),
                Stream.of(new Endpoint(HttpMethod.POST, "/categories", "{\"name\":\"x\"}")));
    }

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;

    private MockHttpServletRequestBuilder build(Endpoint e, String role) {
        MockHttpServletRequestBuilder request = request(e.method(), e.path());
        if (role != null) {
            request.header("Authorization", "Bearer " + jwt.generateToken(1, "u@x.com", role));
        }
        if (e.body() != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(e.body());
        }
        return request;
    }

    @ParameterizedTest
    @MethodSource("writeEndpoints")
    void writeEndpointsRejectAnonymousWith401(Endpoint e) throws Exception {
        mvc.perform(build(e, null))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @ParameterizedTest
    @MethodSource("writeEndpoints")
    void writeEndpointsRejectCustomerWith403(Endpoint e) throws Exception {
        mvc.perform(build(e, "CUSTOMER"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
            .andExpect(jsonPath("$.error.message").value("No tienes permisos para esta acción"));
    }

    @ParameterizedTest
    @MethodSource("adminNotFoundEndpoints")
    void adminPassesTheSecurityLayerAndGetsTheBusinessAnswer(Endpoint e) throws Exception {
        // Nothing exists in the empty schema, so the answer is 404 — never 401/403.
        mvc.perform(build(e, "ADMIN"))
            .andExpect(status().isNotFound());
    }

    @Test
    void adminCanCreateACategory() throws Exception {
        mvc.perform(build(new Endpoint(HttpMethod.POST, "/categories", "{\"name\":\"x\"}"), "ADMIN"))
            .andExpect(status().isCreated());
    }

    @Test
    void readEndpointsArePublic() throws Exception {
        mvc.perform(get("/products")).andExpect(status().isOk());
        mvc.perform(get("/categories")).andExpect(status().isOk());
        mvc.perform(get("/products/999999")).andExpect(status().isNotFound());
    }

    @Test
    void productJsonHasExactlyTheExpressKeysAndFormats() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        Product p = products.save(product(cafe, "Latte", "bebida", "4.5"));

        mvc.perform(get("/products/" + p.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data", hasKey("id")))
            .andExpect(jsonPath("$.data", hasKey("name")))
            .andExpect(jsonPath("$.data", hasKey("description")))
            .andExpect(jsonPath("$.data", hasKey("imageUrl")))
            .andExpect(jsonPath("$.data", hasKey("categoryId")))
            .andExpect(jsonPath("$.data", hasKey("productType")))
            .andExpect(jsonPath("$.data", hasKey("hasSizes")))
            .andExpect(jsonPath("$.data", hasKey("basePrice")))
            .andExpect(jsonPath("$.data", hasKey("stock")))
            .andExpect(jsonPath("$.data", hasKey("isActive")))
            .andExpect(jsonPath("$.data", hasKey("createdAt")))
            .andExpect(jsonPath("$.data", hasKey("updatedAt")))
            .andExpect(jsonPath("$.data", hasKey("category")))
            .andExpect(jsonPath("$.data", hasKey("sizes")))
            .andExpect(jsonPath("$.data", hasKey("modifiers")))
            .andExpect(jsonPath("$.data", not(hasKey("active"))))
            .andExpect(jsonPath("$.data.description").value(nullValue()))
            .andExpect(jsonPath("$.data.imageUrl").value(nullValue()))
            .andExpect(jsonPath("$.data.basePrice").value("4.50"))
            .andExpect(jsonPath("$.data.createdAt")
                    .value(matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z")))
            .andExpect(jsonPath("$.data.updatedAt")
                    .value(matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z")));
    }

    @Test
    void openApiDocumentListsTheCatalogPaths() throws Exception {
        mvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("\"/products\"")))
            .andExpect(content().string(containsString("\"/products/{id}/stock\"")))
            .andExpect(content().string(containsString("\"/categories\"")));
    }
}
```

- [ ] **Step 2: Run it**

Run: `./mvnw -q test -Dtest=CatalogContractE2ETest`
Expected: PASS. If a test fails, fix the production code it points to (for example `@JsonProperty("isActive")` on the record components if the key comes out as `active`, or a missing matcher in `SecurityConfig`), re-run, and keep the test unchanged.

- [ ] **Step 3: Run the whole suite**

Run: `./mvnw -q test`
Expected: BUILD SUCCESS.

- [ ] **Step 4: Commit**

```bash
git add app/backend/src
git commit -m "test(catalog): pin access matrix, JSON contract and OpenAPI exposure"
```

---

### Task 7: Documentation and final verification

**Files:**
- Modify: `CLAUDE.md` (repo root)

**Interfaces:**
- Consumes: the finished module.
- Produces: project docs reflecting that stage 2 is done.

- [ ] **Step 1: Update `CLAUDE.md`**

In the section "Orden de migración", change the first list entry and the follow-up line so that stage 1 reads as done and stage 2 as done:

- Replace `**En ejecución** en rama \`feat/shared-skeleton\`.` with `**Listo** (mergeado).`
- Replace the line `2. catalog → 3. users + auth → 4. addresses → 5. orders → 6. payments. Cada una tendrá su propio plan, escrito cuando la anterior esté lista.` with:

```
2. **catalog** — Plan 2 (`2026-12-22-plan-2-catalog.md`): productos y categorías. **Listo.**
3. users + auth → 4. addresses → 5. orders → 6. payments. Cada una tendrá su propio plan, escrito cuando la anterior esté lista.
```

Also add one bullet to "Convenciones":

```
- Tests de integración y e2e corren contra el esquema real de Prisma: `PostgresTestContainerConfig` aplica `app/legacy-backend-express/prisma/migrations/*/migration.sql`. Las entidades usan identificadores entrecomillados (`globally_quoted_identifiers`) y `PhysicalNamingStrategyStandardImpl` para coincidir con Prisma.
```

- [ ] **Step 2: Run the whole suite one last time**

Run: `./mvnw -q test` from `app/backend`
Expected: BUILD SUCCESS, 0 failures, 0 errors.

- [ ] **Step 3: Boot the app against a throwaway Postgres and hit the real endpoints (smoke)**

Start a throwaway database that you will stop afterwards, apply the Prisma migrations to it, run the app with the dev profile, and check the public reads:

```bash
docker run -d --rm --name cv-smoke -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=coffeevibes -p 55432:5432 postgres:16-alpine
# wait until `docker exec cv-smoke pg_isready -U postgres` succeeds, then:
for f in $(ls -d ../legacy-backend-express/prisma/migrations/*/ | sort); do docker exec -i cv-smoke psql -U postgres -d coffeevibes -v ON_ERROR_STOP=1 < "${f}migration.sql"; done
DB_URL=jdbc:postgresql://localhost:55432/coffeevibes DB_USER=postgres DB_PASSWORD=postgres ./mvnw -q spring-boot:run &
# once started:
curl -s localhost:3000/api/products
curl -s localhost:3000/api/categories
curl -s -o /dev/null -w "%{http_code}\n" -X POST localhost:3000/api/categories -H 'Content-Type: application/json' -d '{"name":"x"}'
```

Expected: `{"success":true,"data":[],"pagination":{"page":1,"limit":20,"total":0,"totalPages":0}}`, `{"success":true,"data":[]}`, and `401`. Then stop only the processes you started (the `spring-boot:run` JVM by its PID and `docker stop cv-smoke`).

- [ ] **Step 4: Commit**

```bash
git add CLAUDE.md
git commit -m "docs: mark catalog stage as done"
```
