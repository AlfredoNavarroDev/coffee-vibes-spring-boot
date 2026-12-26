# Users + Auth Modules Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Migrate register, password login, Google login, profile and the admin user list from Express to Spring Boot with the same API contract.

**Architecture:** `users/` owns the `User` entity and repository plus `GET /users`; `auth/` depends on `users/` and owns the four `/auth/*` endpoints. Google verification sits behind a `GoogleTokenVerifier` interface so no test calls Google. A small BCrypt encoder in `shared/security` keeps Node's 72-byte truncation.

**Tech Stack:** Java 21, Spring Boot 4.2.1, Spring Data JPA, Spring Security + jjwt, Jakarta Validation, `google-api-client` 2.9.4, JUnit 5, Mockito, MockMvc, Testcontainers (PostgreSQL 16).

**Spec:** `docs/superpowers/specs/2026-12-26-users-auth-module-design.md` (binding). General spec: `docs/superpowers/specs/2026-12-22-spring-boot-migration-design.md`. Express reference: `app/legacy-backend-express/src/modules/{auth,users}/`.

## Global Constraints

- Branch `feat/users-auth`. Do not push or merge.
- Commits: Conventional Commits; **never add a `Co-Authored-By` trailer or any attribution line** (explicit user instruction). Never commit `.env` or credentials.
- Do not modify `app/frontend` or `app/legacy-backend-express`.
- Run Maven from `app/backend`: `export JAVA_HOME="C:/Users/Alfredo/.jdks/corretto-21.0.12"; ./mvnw -q test -Dtest=<Class>`. Docker must be running.
- Base package `com.alfredontdev.coffeevibes`. Context path `/api` (MockMvc paths omit it).
- Success envelope `ApiResponse`; errors use the existing `ErrorResponse` envelope. Spanish messages are copied literally.
- Roles: `CUSTOMER` and `ADMIN` only.
- `password` never appears in any response. Null fields are sent as `null`.
- Emails are stored and compared exactly as received (no lower-casing, no trimming).
- Spring Boot 4: test slices live in `org.springframework.boot.<starter>.test.autoconfigure`; `@MockitoBean` is `org.springframework.test.context.bean.override.mockito.MockitoBean`. If an import does not resolve, find the real one in the jar; do not change the design.
- TDD: failing test first. YAGNI: no refresh tokens, rate limiting, email verification or user editing.

## File Structure

```
app/backend/src/main/java/com/alfredontdev/coffeevibes/
├── users/
│   ├── entity/{Role,User}.java
│   ├── repository/{UserRepository,UserCounts}.java
│   ├── dto/UserListItem.java
│   ├── service/UserService.java
│   └── controller/UserController.java
├── auth/
│   ├── dto/{RegisterRequest,LoginRequest,GoogleLoginRequest,AuthUser,AuthResponse,ProfileResponse}.java
│   ├── google/{GoogleIdentity,GoogleTokenVerifier,GoogleApiTokenVerifier,GoogleProperties}.java
│   ├── service/AuthService.java
│   └── controller/AuthController.java
└── shared/
    ├── error/UnauthorizedException.java
    └── security/{TruncatingBCryptPasswordEncoder.java, SecurityConfig.java, JwtService.java}
```

---

### Task 1: `User` entity and repository

**Files:**
- Create: `app/backend/src/main/java/com/alfredontdev/coffeevibes/users/entity/{Role,User}.java`
- Create: `app/backend/src/main/java/com/alfredontdev/coffeevibes/users/repository/{UserRepository,UserCounts}.java`
- Test: `app/backend/src/test/java/com/alfredontdev/coffeevibes/users/UserRepositoryTest.java`

**Interfaces:**
- Consumes: `PostgresTestContainerConfig` (boots Postgres with the Prisma migrations).
- Produces:
  - `enum Role { CUSTOMER, ADMIN }`
  - `User` with `new User(String email, String name, String password)` (role `CUSTOMER`), Lombok getters/setters for `id (Integer), email, name, password, role, googleId, phone, createdAt (LocalDateTime), updatedAt (LocalDateTime)`
  - `UserRepository extends JpaRepository<User, Integer>`: `Optional<User> findByEmail(String)`, `Optional<User> findByGoogleId(String)`, `List<UserCounts> findCounts()`
  - `UserCounts`: `Integer getUserId()`, `Long getOrders()`, `Long getAddresses()`

- [ ] **Step 1: Write the failing test**

```java
package com.alfredontdev.coffeevibes.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.Role;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserCounts;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class UserRepositoryTest {

    @Autowired UserRepository users;
    @Autowired EntityManager em;

    @Test
    void mapsUserWithNativeRoleEnumAndTimestamps() {
        User admin = new User("admin@x.com", "Admin", "hash");
        admin.setRole(Role.ADMIN);
        admin.setGoogleId("g-1");
        users.saveAndFlush(admin);
        em.clear();

        User loaded = users.findByEmail("admin@x.com").orElseThrow();

        assertThat(loaded.getRole()).isEqualTo(Role.ADMIN);
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
        assertThat(users.findByGoogleId("g-1")).isPresent();
        assertThat(users.findByEmail("ADMIN@x.com")).isEmpty();
    }

    @Test
    void newUserDefaultsToCustomer() {
        User saved = users.saveAndFlush(new User("c@x.com", null, null));

        assertThat(saved.getRole()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    void duplicateEmailViolatesTheUniqueIndex() {
        users.saveAndFlush(new User("c@x.com", "A", "h"));

        assertThatThrownBy(() -> users.saveAndFlush(new User("c@x.com", "B", "h")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void countsOrdersAndAddressesPerUser() {
        User buyer = users.saveAndFlush(new User("buyer@x.com", "B", "h"));
        User idle = users.saveAndFlush(new User("idle@x.com", "I", "h"));
        for (int i = 0; i < 2; i++) {
            em.createNativeQuery("insert into \"Address\" (\"userId\", \"street\", \"city\") values (:u, 's', 'c')")
                    .setParameter("u", buyer.getId()).executeUpdate();
        }
        em.createNativeQuery("insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"total\", \"updatedAt\") "
                        + "values (:u, 'LOCAL', 1, 1, now())")
                .setParameter("u", buyer.getId()).executeUpdate();

        assertThat(users.findCounts())
                .extracting(UserCounts::getUserId, UserCounts::getOrders, UserCounts::getAddresses)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(buyer.getId(), 1L, 2L),
                        org.assertj.core.groups.Tuple.tuple(idle.getId(), 0L, 0L));
    }
}
```

- [ ] **Step 2: Run it and check it fails**

Run: `./mvnw -q test -Dtest=UserRepositoryTest`
Expected: compilation error, package `users.entity` does not exist.

- [ ] **Step 3: Implement**

`users/entity/Role.java`:

```java
package com.alfredontdev.coffeevibes.users.entity;

public enum Role { CUSTOMER, ADMIN }
```

`users/entity/User.java`:

```java
package com.alfredontdev.coffeevibes.users.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Getter
@Setter
@NoArgsConstructor
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true)
    private String email;

    private String name;

    /** Null for accounts that only sign in with Google. */
    private String password;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private Role role = Role.CUSTOMER;

    @Column(unique = true)
    private String googleId;

    private String phone;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    public User(String email, String name, String password) {
        this.email = email;
        this.name = name;
        this.password = password;
    }

    /** Prisma's @updatedAt is client-side, so the database has no default for it. Always UTC. */
    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }
}
```

`users/repository/UserCounts.java`:

```java
package com.alfredontdev.coffeevibes.users.repository;

public interface UserCounts {
    Integer getUserId();

    Long getOrders();

    Long getAddresses();
}
```

`users/repository/UserRepository.java`:

```java
package com.alfredontdev.coffeevibes.users.repository;

import com.alfredontdev.coffeevibes.users.entity.User;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Integer> {

    Optional<User> findByEmail(String email);

    Optional<User> findByGoogleId(String googleId);

    /** Native because Order and Address have no entities until their own migration stages. */
    @Query(nativeQuery = true, value = """
            select u."id" as "userId",
                   (select count(*) from "Order" o where o."userId" = u."id") as "orders",
                   (select count(*) from "Address" a where a."userId" = u."id") as "addresses"
            from "User" u
            """)
    List<UserCounts> findCounts();
}
```

- [ ] **Step 4: Run it and check it passes**

Run: `./mvnw -q test -Dtest=UserRepositoryTest`
Expected: 4 tests, 0 failures.

- [ ] **Step 5: Commit**

```bash
git add app/backend/src
git commit -m "feat(users): map the User table and count orders and addresses"
```

---

### Task 2: `UnauthorizedException` and 72-byte BCrypt encoder

**Files:**
- Create: `app/backend/src/main/java/com/alfredontdev/coffeevibes/shared/error/UnauthorizedException.java`
- Create: `app/backend/src/main/java/com/alfredontdev/coffeevibes/shared/security/TruncatingBCryptPasswordEncoder.java`
- Modify: `shared/security/SecurityConfig.java` (`passwordEncoder` bean), `shared/security/JwtService.java` (`invalid()`)
- Test: `app/backend/src/test/java/com/alfredontdev/coffeevibes/shared/security/TruncatingBCryptPasswordEncoderTest.java`

**Interfaces:**
- Produces: `new UnauthorizedException(String message)` (401, `UNAUTHORIZED`); a `PasswordEncoder` bean that accepts any password length.

- [ ] **Step 1: Write the failing test**

Both hashes below were generated with Node's `bcrypt` (the library Express uses).

```java
package com.alfredontdev.coffeevibes.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TruncatingBCryptPasswordEncoderTest {

    private static final String NODE_ADMIN123 = "$2b$10$Tf/OXc3X0A7l45jVD6CI1uRF0YGCWhZkum3iSQ8bGQcPhmnIGw35y";
    /** Node hash of 72 'a' followed by "XYZ". */
    private static final String NODE_LONG = "$2b$10$ARCphrdqS01EJXLuXw.12uT9DeOs.AdikNjC7sox.Ff448guDVmKG";

    private final TruncatingBCryptPasswordEncoder encoder = new TruncatingBCryptPasswordEncoder();

    @Test
    void readsHashesCreatedByNode() {
        assertThat(encoder.matches("admin123", NODE_ADMIN123)).isTrue();
        assertThat(encoder.matches("admin124", NODE_ADMIN123)).isFalse();
    }

    @Test
    void ignoresBytesAfterThe72ndLikeNode() {
        assertThat(encoder.matches("a".repeat(72) + "XYZ", NODE_LONG)).isTrue();
        assertThat(encoder.matches("a".repeat(72), NODE_LONG)).isTrue();
        assertThat(encoder.matches("a".repeat(71), NODE_LONG)).isFalse();
    }

    @Test
    void encodesLongAndMultibytePasswords() {
        String password = "ñ".repeat(50); // 100 UTF-8 bytes

        String hash = encoder.encode(password);

        assertThat(hash).startsWith("$2b$10$");
        assertThat(encoder.matches(password, hash)).isTrue();
    }

    @Test
    void malformedHashDoesNotMatch() {
        assertThat(encoder.matches("x", "not-a-hash")).isFalse();
        assertThat(encoder.matches("x", "$2b$broken")).isFalse();
    }
}
```

- [ ] **Step 2: Run it and check it fails**

Run: `./mvnw -q test -Dtest=TruncatingBCryptPasswordEncoderTest`
Expected: compilation error, class not found.

- [ ] **Step 3: Implement**

`TruncatingBCryptPasswordEncoder.java`:

```java
package com.alfredontdev.coffeevibes.shared.security;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * BCrypt only uses the first 72 bytes. Node's bcrypt (Express) silently truncates, while Spring's
 * encoder rejects longer input, so truncate here to keep existing hashes and passwords working.
 */
public class TruncatingBCryptPasswordEncoder implements PasswordEncoder {

    private static final int MAX_BYTES = 72;

    @Override
    public String encode(CharSequence rawPassword) {
        return BCrypt.hashpw(bytes(rawPassword), BCrypt.gensalt("$2b", 10));
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        if (encodedPassword == null || !encodedPassword.startsWith("$2")) {
            return false;
        }
        try {
            return BCrypt.checkpw(bytes(rawPassword), encodedPassword);
        } catch (IllegalArgumentException | StringIndexOutOfBoundsException e) {
            return false;
        }
    }

    private static byte[] bytes(CharSequence raw) {
        byte[] all = raw.toString().getBytes(StandardCharsets.UTF_8);
        return all.length <= MAX_BYTES ? all : Arrays.copyOf(all, MAX_BYTES);
    }
}
```

`UnauthorizedException.java`:

```java
package com.alfredontdev.coffeevibes.shared.error;

import org.springframework.http.HttpStatus;

public class UnauthorizedException extends AppException {
    public UnauthorizedException(String message) {
        super(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", message);
    }
}
```

In `SecurityConfig`, replace the bean and drop the `BCryptPasswordEncoder` import:

```java
    @Bean
    PasswordEncoder passwordEncoder() { return new TruncatingBCryptPasswordEncoder(); }
```

In `JwtService`, replace `invalid()`, import `UnauthorizedException`, and remove the `HttpStatus` import:

```java
    private static AppException invalid() {
        return new UnauthorizedException("Token inválido o expirado");
    }
```

- [ ] **Step 4: Run the tests**

Run: `./mvnw -q test -Dtest='TruncatingBCryptPasswordEncoderTest,JwtServiceTest,SecurityE2ETest'`
Expected: 0 failures.

- [ ] **Step 5: Commit**

```bash
git add app/backend/src
git commit -m "feat(shared): add UnauthorizedException and Node-compatible BCrypt encoder"
```

---

### Task 3: Register, login and profile

**Files:**
- Create: `auth/dto/{RegisterRequest,LoginRequest,AuthUser,AuthResponse,ProfileResponse}.java`
- Create: `auth/service/AuthService.java`, `auth/controller/AuthController.java`
- Modify: `shared/security/SecurityConfig.java`
- Test: `app/backend/src/test/java/com/alfredontdev/coffeevibes/auth/{AuthServiceTest,AuthE2ETest}.java`

**Interfaces:**
- Consumes: `UserRepository`, `User`, `Role` (Task 1); `PasswordEncoder`, `UnauthorizedException` (Task 2); existing `JwtService.generateToken(Integer id, String email, String role)`, `AuthenticatedUser(id, email, role)`, `ConflictException`, `NotFoundException`, `ApiResponse.ok(data[, message])`.
- Produces:
  - `AuthService(UserRepository, PasswordEncoder, JwtService)`: `AuthResponse register(RegisterRequest)`, `AuthResponse login(LoginRequest)`, `ProfileResponse profile(Integer userId)`, private `AuthResponse session(User)`
  - `AuthResponse(String token, AuthUser user)`, `AuthUser(Integer id, String email, String name, Role role)`

- [ ] **Step 1: Write the failing unit test**

```java
package com.alfredontdev.coffeevibes.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.auth.dto.AuthResponse;
import com.alfredontdev.coffeevibes.auth.dto.LoginRequest;
import com.alfredontdev.coffeevibes.auth.dto.RegisterRequest;
import com.alfredontdev.coffeevibes.auth.service.AuthService;
import com.alfredontdev.coffeevibes.shared.error.ConflictException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import com.alfredontdev.coffeevibes.shared.error.UnauthorizedException;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.users.entity.Role;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock UserRepository users;
    @Mock PasswordEncoder passwords;
    @Mock JwtService jwt;
    @InjectMocks AuthService service;

    private static User user(int id, String email, String password) {
        User u = new User(email, "Ana", password);
        u.setId(id);
        return u;
    }

    @Test
    void registerStoresTheHashAndReturnsATokenForACustomer() {
        when(users.findByEmail("a@x.com")).thenReturn(Optional.empty());
        when(passwords.encode("secret1")).thenReturn("hashed");
        when(users.saveAndFlush(any(User.class))).thenAnswer(i -> {
            User saved = i.getArgument(0);
            assertThat(saved.getPassword()).isEqualTo("hashed");
            saved.setId(7);
            return saved;
        });
        when(jwt.generateToken(7, "a@x.com", "CUSTOMER")).thenReturn("tok");

        AuthResponse response = service.register(new RegisterRequest("a@x.com", "Ana", "secret1"));

        assertThat(response.token()).isEqualTo("tok");
        assertThat(response.user().id()).isEqualTo(7);
        assertThat(response.user().role()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    void registerWithUsedEmailIsAConflict() {
        when(users.findByEmail("a@x.com")).thenReturn(Optional.of(user(1, "a@x.com", "h")));

        assertThatThrownBy(() -> service.register(new RegisterRequest("a@x.com", "Ana", "secret1")))
                .isInstanceOf(ConflictException.class)
                .hasMessage("El email ya está registrado");
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void registerLosingTheEmailRaceIsAConflict() {
        when(users.findByEmail("a@x.com")).thenReturn(Optional.empty());
        when(passwords.encode("secret1")).thenReturn("hashed");
        when(users.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("dup"));

        assertThatThrownBy(() -> service.register(new RegisterRequest("a@x.com", "Ana", "secret1")))
                .isInstanceOf(ConflictException.class)
                .hasMessage("El email ya está registrado");
    }

    @Test
    void loginReturnsATokenWhenThePasswordMatches() {
        when(users.findByEmail("a@x.com")).thenReturn(Optional.of(user(1, "a@x.com", "hashed")));
        when(passwords.matches("secret1", "hashed")).thenReturn(true);
        when(jwt.generateToken(1, "a@x.com", "CUSTOMER")).thenReturn("tok");

        assertThat(service.login(new LoginRequest("a@x.com", "secret1")).token()).isEqualTo("tok");
    }

    @Test
    void loginRejectsUnknownEmailGoogleOnlyAccountAndWrongPasswordAlike() {
        when(users.findByEmail("nobody@x.com")).thenReturn(Optional.empty());
        when(users.findByEmail("google@x.com")).thenReturn(Optional.of(user(1, "google@x.com", null)));
        when(users.findByEmail("a@x.com")).thenReturn(Optional.of(user(2, "a@x.com", "hashed")));
        when(passwords.matches(anyString(), anyString())).thenReturn(false);

        for (String email : new String[] {"nobody@x.com", "google@x.com", "a@x.com"}) {
            assertThatThrownBy(() -> service.login(new LoginRequest(email, "nope")))
                    .isInstanceOf(UnauthorizedException.class)
                    .hasMessage("Credenciales inválidas");
        }
    }

    @Test
    void profileOfADeletedUserIsNotFound() {
        when(users.findById(9)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.profile(9))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Usuario no encontrado");
    }
}
```

- [ ] **Step 2: Write the failing e2e test**

```java
package com.alfredontdev.coffeevibes.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
@Transactional
class AuthE2ETest {

    private static final String NODE_ADMIN123 = "$2b$10$Tf/OXc3X0A7l45jVD6CI1uRF0YGCWhZkum3iSQ8bGQcPhmnIGw35y";

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;

    private ResultActions postJson(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void registerReturns201WithTokenAndPublicUserFields() throws Exception {
        postJson("/auth/register", "{\"email\":\"ana@x.com\",\"name\":\"Ana\",\"password\":\"secret1\"}")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Registro exitoso"))
            .andExpect(jsonPath("$.data.token").isNotEmpty())
            .andExpect(jsonPath("$.data.user.email").value("ana@x.com"))
            .andExpect(jsonPath("$.data.user.name").value("Ana"))
            .andExpect(jsonPath("$.data.user.role").value("CUSTOMER"))
            .andExpect(jsonPath("$.data.user.password").doesNotExist());

        assertThat(users.findByEmail("ana@x.com").orElseThrow().getPassword()).startsWith("$2b$10$");
    }

    @Test
    void registerAndLoginAcceptPasswordsLongerThan72Bytes() throws Exception {
        String password = "p".repeat(100);
        postJson("/auth/register", "{\"email\":\"long@x.com\",\"name\":\"L\",\"password\":\"" + password + "\"}")
            .andExpect(status().isCreated());

        postJson("/auth/login", "{\"email\":\"long@x.com\",\"password\":\"" + password + "\"}")
            .andExpect(status().isOk());
    }

    @Test
    void registerWithUsedEmailIs409() throws Exception {
        users.saveAndFlush(new User("ana@x.com", "Ana", "h"));

        postJson("/auth/register", "{\"email\":\"ana@x.com\",\"name\":\"Ana\",\"password\":\"secret1\"}")
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("CONFLICT"))
            .andExpect(jsonPath("$.error.message").value("El email ya está registrado"));
    }

    @Test
    void registerWithMissingFieldsListsEveryExpressMessage() throws Exception {
        postJson("/auth/register", "{}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.message").value("Datos inválidos"))
            .andExpect(jsonPath("$.error.details.length()").value(3))
            .andExpect(jsonPath("$.error.details[?(@.field=='email')].message").value("Email inválido"))
            .andExpect(jsonPath("$.error.details[?(@.field=='name')].message").value("Nombre requerido"))
            .andExpect(jsonPath("$.error.details[?(@.field=='password')].message")
                    .value("Password debe tener al menos 6 caracteres"));
    }

    @Test
    void registerRejectsBadEmailsAndShortPasswordsWithOneDetailPerField() throws Exception {
        for (String email : new String[] {"", "a@b", "no-arroba", "a b@x.com"}) {
            postJson("/auth/register", "{\"email\":\"" + email + "\",\"name\":\"A\",\"password\":\"12345\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.length()").value(2));
        }
    }

    @Test
    void loginWorksWithAHashCreatedByNode() throws Exception {
        users.saveAndFlush(new User("admin@x.com", "Admin", NODE_ADMIN123));

        postJson("/auth/login", "{\"email\":\"admin@x.com\",\"password\":\"admin123\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.message").value("Login exitoso"))
            .andExpect(jsonPath("$.data.token").isNotEmpty())
            .andExpect(jsonPath("$.data.user.email").value("admin@x.com"));
    }

    @Test
    void loginWithWrongPasswordIs401() throws Exception {
        users.saveAndFlush(new User("admin@x.com", "Admin", NODE_ADMIN123));

        postJson("/auth/login", "{\"email\":\"admin@x.com\",\"password\":\"bad\"}")
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"))
            .andExpect(jsonPath("$.error.message").value("Credenciales inválidas"));
    }

    @Test
    void loginValidation() throws Exception {
        postJson("/auth/login", "{\"email\":\"a@x.com\",\"password\":\"\"}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.details[0].field").value("password"))
            .andExpect(jsonPath("$.error.details[0].message").value("Password requerido"));
    }

    @Test
    void meReturnsTheProfileWithNullFields() throws Exception {
        User ana = users.saveAndFlush(new User("ana@x.com", "Ana", "h"));
        String token = jwt.generateToken(ana.getId(), ana.getEmail(), "CUSTOMER");

        mvc.perform(get("/auth/me").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value(ana.getId()))
            .andExpect(jsonPath("$.data.role").value("CUSTOMER"))
            .andExpect(jsonPath("$.data.phone").value((Object) null))
            .andExpect(jsonPath("$.data.googleId").value((Object) null))
            .andExpect(jsonPath("$.data.createdAt").isNotEmpty())
            .andExpect(jsonPath("$.data.password").doesNotExist());
    }

    @Test
    void meWithoutTokenIs401AndUnknownUserIs404() throws Exception {
        mvc.perform(get("/auth/me"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.message").value("Token no proporcionado"));

        mvc.perform(get("/auth/me")
                .header("Authorization", "Bearer " + jwt.generateToken(999999, "gone@x.com", "CUSTOMER")))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.message").value("Usuario no encontrado"));
    }
}
```

- [ ] **Step 3: Run them and check they fail**

Run: `./mvnw -q test -Dtest='AuthServiceTest,AuthE2ETest'`
Expected: compilation error, package `auth.service` does not exist.

- [ ] **Step 4: Implement**

DTOs, one file each under `auth/dto/`:

```java
package com.alfredontdev.coffeevibes.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** @NotNull and @Email/@Size never fire together, so each field yields a single message, as in Express. */
public record RegisterRequest(
        @NotNull(message = "Email inválido")
        @Email(regexp = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$", message = "Email inválido")
        String email,
        @NotEmpty(message = "Nombre requerido")
        String name,
        @NotNull(message = "Password debe tener al menos 6 caracteres")
        @Size(min = 6, message = "Password debe tener al menos 6 caracteres")
        String password) {}
```

```java
package com.alfredontdev.coffeevibes.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public record LoginRequest(
        @NotNull(message = "Email inválido")
        @Email(regexp = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$", message = "Email inválido")
        String email,
        @NotEmpty(message = "Password requerido")
        String password) {}
```

```java
package com.alfredontdev.coffeevibes.auth.dto;

import com.alfredontdev.coffeevibes.users.entity.Role;

public record AuthUser(Integer id, String email, String name, Role role) {}
```

```java
package com.alfredontdev.coffeevibes.auth.dto;

public record AuthResponse(String token, AuthUser user) {}
```

```java
package com.alfredontdev.coffeevibes.auth.dto;

import com.alfredontdev.coffeevibes.users.entity.Role;
import java.time.Instant;

public record ProfileResponse(
        Integer id,
        String email,
        String name,
        Role role,
        String phone,
        String googleId,
        Instant createdAt) {}
```

`auth/service/AuthService.java`:

```java
package com.alfredontdev.coffeevibes.auth.service;

import com.alfredontdev.coffeevibes.auth.dto.AuthResponse;
import com.alfredontdev.coffeevibes.auth.dto.AuthUser;
import com.alfredontdev.coffeevibes.auth.dto.LoginRequest;
import com.alfredontdev.coffeevibes.auth.dto.ProfileResponse;
import com.alfredontdev.coffeevibes.auth.dto.RegisterRequest;
import com.alfredontdev.coffeevibes.shared.error.ConflictException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import com.alfredontdev.coffeevibes.shared.error.UnauthorizedException;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.time.ZoneOffset;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** No class-level transaction: each repository call commits on its own, so a lost race can be handled. */
@Service
public class AuthService {

    private static final String EMAIL_TAKEN = "El email ya está registrado";

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final JwtService jwt;

    public AuthService(UserRepository users, PasswordEncoder passwords, JwtService jwt) {
        this.users = users;
        this.passwords = passwords;
        this.jwt = jwt;
    }

    public AuthResponse register(RegisterRequest request) {
        if (users.findByEmail(request.email()).isPresent()) {
            throw new ConflictException(EMAIL_TAKEN);
        }
        User user = new User(request.email(), request.name(), passwords.encode(request.password()));
        try {
            return session(users.saveAndFlush(user));
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException(EMAIL_TAKEN); // lost the race against a concurrent register
        }
    }

    public AuthResponse login(LoginRequest request) {
        User user = users.findByEmail(request.email())
                .filter(u -> u.getPassword() != null && passwords.matches(request.password(), u.getPassword()))
                .orElseThrow(() -> new UnauthorizedException("Credenciales inválidas"));
        return session(user);
    }

    public ProfileResponse profile(Integer userId) {
        User u = users.findById(userId)
                .orElseThrow(() -> new NotFoundException("Usuario no encontrado"));
        return new ProfileResponse(u.getId(), u.getEmail(), u.getName(), u.getRole(), u.getPhone(),
                u.getGoogleId(), u.getCreatedAt().toInstant(ZoneOffset.UTC));
    }

    private AuthResponse session(User u) {
        String token = jwt.generateToken(u.getId(), u.getEmail(), u.getRole().name());
        return new AuthResponse(token, new AuthUser(u.getId(), u.getEmail(), u.getName(), u.getRole()));
    }
}
```

`auth/controller/AuthController.java`:

```java
package com.alfredontdev.coffeevibes.auth.controller;

import com.alfredontdev.coffeevibes.auth.dto.AuthResponse;
import com.alfredontdev.coffeevibes.auth.dto.LoginRequest;
import com.alfredontdev.coffeevibes.auth.dto.ProfileResponse;
import com.alfredontdev.coffeevibes.auth.dto.RegisterRequest;
import com.alfredontdev.coffeevibes.auth.service.AuthService;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import com.alfredontdev.coffeevibes.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService service;

    public AuthController(AuthService service) {
        this.service = service;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok(service.register(request), "Registro exitoso");
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(service.login(request), "Login exitoso");
    }

    @GetMapping("/me")
    public ApiResponse<ProfileResponse> me(@AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.profile(user.id()));
    }
}
```

In `SecurityConfig`, add right after the catalog `GET` matcher:

```java
                .requestMatchers(HttpMethod.POST, "/auth/register", "/auth/login", "/auth/google").permitAll()
```

- [ ] **Step 5: Run the tests**

Run: `./mvnw -q test -Dtest='AuthServiceTest,AuthE2ETest'`
Expected: 0 failures.

- [ ] **Step 6: Commit**

```bash
git add app/backend/src
git commit -m "feat(auth): add register, login and profile endpoints"
```

---

### Task 4: Google login

**Files:**
- Modify: `app/backend/pom.xml`, `app/backend/src/main/resources/application.yml`, `auth/service/AuthService.java`, `auth/controller/AuthController.java`
- Create: `auth/google/{GoogleIdentity,GoogleTokenVerifier,GoogleProperties,GoogleApiTokenVerifier}.java`, `auth/dto/GoogleLoginRequest.java`
- Test: `app/backend/src/test/java/com/alfredontdev/coffeevibes/auth/google/GoogleApiTokenVerifierTest.java`, `auth/{GoogleLoginServiceTest,GoogleLoginE2ETest}.java`

**Interfaces:**
- Consumes: `AuthService.session(User)` (Task 3), `UserRepository` (Task 1).
- Produces:
  - `record GoogleIdentity(String googleId, String email, String name)` (`name` never null)
  - `interface GoogleTokenVerifier { GoogleIdentity verify(String credential); }`
  - `AuthService(UserRepository, PasswordEncoder, JwtService, GoogleTokenVerifier)`, `AuthResponse googleLogin(GoogleLoginRequest)`

- [ ] **Step 1: Add the dependency** to `pom.xml`, after `springdoc`:

```xml
		<dependency>
			<groupId>com.google.api-client</groupId>
			<artifactId>google-api-client</artifactId>
			<version>2.9.4</version>
		</dependency>
```

- [ ] **Step 2: Write the failing tests**

`GoogleApiTokenVerifierTest.java` (no network: the bogus credential fails while being parsed):

```java
package com.alfredontdev.coffeevibes.auth.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class GoogleApiTokenVerifierTest {

    private static GoogleIdToken.Payload payload(String sub, String email, Boolean verified, String name) {
        GoogleIdToken.Payload p = new GoogleIdToken.Payload();
        p.setSubject(sub);
        p.setEmail(email);
        p.setEmailVerified(verified);
        p.set("name", name);
        return p;
    }

    private static void assertAppError(Runnable call, HttpStatus status, String code, String message) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(AppException.class, e -> {
            assertThat(e.status()).isEqualTo(status);
            assertThat(e.code()).isEqualTo(code);
            assertThat(e.getMessage()).isEqualTo(message);
        });
    }

    @Test
    void withoutClientIdGoogleLoginIsNotConfigured() {
        var verifier = new GoogleApiTokenVerifier(new GoogleProperties(""));

        assertAppError(() -> verifier.verify("abc"), HttpStatus.INTERNAL_SERVER_ERROR,
                "GOOGLE_AUTH_NOT_CONFIGURED", "Google Login no está configurado");
    }

    @Test
    void malformedCredentialCannotBeVerified() {
        var verifier = new GoogleApiTokenVerifier(new GoogleProperties("client-id"));

        assertAppError(() -> verifier.verify("abc"), HttpStatus.UNAUTHORIZED,
                "INVALID_GOOGLE_TOKEN", "No se pudo verificar Google Login");
    }

    @Test
    void payloadBecomesAnIdentity() {
        assertThat(GoogleApiTokenVerifier.toIdentity(payload("s", "ana@x.com", true, "Ana")))
                .isEqualTo(new GoogleIdentity("s", "ana@x.com", "Ana"));
        assertThat(GoogleApiTokenVerifier.toIdentity(payload("s", "ana@x.com", true, null)).name())
                .isEqualTo("ana");
    }

    @Test
    void incompletePayloadIsRejected() {
        for (var bad : new GoogleIdToken.Payload[] {
                payload(null, "a@x.com", true, "A"),
                payload("s", null, true, "A"),
                payload("s", "a@x.com", false, "A"),
                payload("s", "a@x.com", null, "A")}) {
            assertAppError(() -> GoogleApiTokenVerifier.toIdentity(bad), HttpStatus.UNAUTHORIZED,
                    "INVALID_GOOGLE_TOKEN", "Token de Google inválido");
        }
    }
}
```

`GoogleLoginServiceTest.java`:

```java
package com.alfredontdev.coffeevibes.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.auth.dto.AuthResponse;
import com.alfredontdev.coffeevibes.auth.dto.GoogleLoginRequest;
import com.alfredontdev.coffeevibes.auth.google.GoogleIdentity;
import com.alfredontdev.coffeevibes.auth.google.GoogleTokenVerifier;
import com.alfredontdev.coffeevibes.auth.service.AuthService;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class GoogleLoginServiceTest {

    @Mock UserRepository users;
    @Mock PasswordEncoder passwords;
    @Mock JwtService jwt;
    @Mock GoogleTokenVerifier google;
    @InjectMocks AuthService service;

    private static final GoogleLoginRequest REQUEST = new GoogleLoginRequest("cred");

    private void googleSays() {
        when(google.verify("cred")).thenReturn(new GoogleIdentity("g-1", "ana@x.com", "Ana"));
        when(jwt.generateToken(any(), any(), any())).thenReturn("tok");
    }

    private static User existing(String password, String googleId) {
        User u = new User("ana@x.com", "Ana", password);
        u.setId(3);
        u.setGoogleId(googleId);
        return u;
    }

    @Test
    void knownGoogleIdLogsInWithoutChanges() {
        googleSays();
        when(users.findByGoogleId("g-1")).thenReturn(Optional.of(existing("hashed", "g-1")));

        assertThat(service.googleLogin(REQUEST).user().id()).isEqualTo(3);
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void linkingAnExistingEmailRemovesItsPassword() {
        googleSays();
        User preRegistered = existing("attacker-hash", null);
        when(users.findByGoogleId("g-1")).thenReturn(Optional.empty());
        when(users.findByEmail("ana@x.com")).thenReturn(Optional.of(preRegistered));
        when(users.saveAndFlush(preRegistered)).thenReturn(preRegistered);

        service.googleLogin(REQUEST);

        assertThat(preRegistered.getGoogleId()).isEqualTo("g-1");
        assertThat(preRegistered.getPassword()).isNull();
    }

    @Test
    void newEmailCreatesAPasswordlessCustomer() {
        googleSays();
        when(users.findByGoogleId("g-1")).thenReturn(Optional.empty());
        when(users.findByEmail("ana@x.com")).thenReturn(Optional.empty());
        when(users.saveAndFlush(any(User.class))).thenAnswer(i -> {
            User saved = i.getArgument(0);
            assertThat(saved.getPassword()).isNull();
            assertThat(saved.getGoogleId()).isEqualTo("g-1");
            assertThat(saved.getName()).isEqualTo("Ana");
            saved.setId(8);
            return saved;
        });

        AuthResponse response = service.googleLogin(REQUEST);

        assertThat(response.user().id()).isEqualTo(8);
        assertThat(response.token()).isEqualTo("tok");
    }

    @Test
    void losingTheFirstLoginRaceReadsTheWinner() {
        googleSays();
        when(users.findByGoogleId("g-1"))
                .thenReturn(Optional.empty(), Optional.of(existing(null, "g-1")));
        when(users.findByEmail("ana@x.com")).thenReturn(Optional.empty());
        when(users.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("dup"));

        assertThat(service.googleLogin(REQUEST).user().id()).isEqualTo(3);
    }
}
```

`GoogleLoginE2ETest.java`:

```java
package com.alfredontdev.coffeevibes.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.auth.google.GoogleIdentity;
import com.alfredontdev.coffeevibes.auth.google.GoogleTokenVerifier;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
@Transactional
class GoogleLoginE2ETest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @MockitoBean GoogleTokenVerifier google;

    private ResultActions googleLogin(String body) throws Exception {
        return mvc.perform(post("/auth/google").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void createsTheUserAndReturnsASession() throws Exception {
        when(google.verify("cred")).thenReturn(new GoogleIdentity("g-1", "new@x.com", "New"));

        googleLogin("{\"credential\":\"cred\"}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.message").value("Login con Google exitoso"))
            .andExpect(jsonPath("$.data.token").isNotEmpty())
            .andExpect(jsonPath("$.data.user.email").value("new@x.com"))
            .andExpect(jsonPath("$.data.user.role").value("CUSTOMER"));

        assertThat(users.findByGoogleId("g-1")).isPresent();
    }

    @Test
    void preRegisteredPasswordStopsWorkingAfterGoogleLinks() throws Exception {
        users.saveAndFlush(new User("victim@x.com", "Attacker",
                "$2b$10$Tf/OXc3X0A7l45jVD6CI1uRF0YGCWhZkum3iSQ8bGQcPhmnIGw35y"));
        when(google.verify("cred")).thenReturn(new GoogleIdentity("g-2", "victim@x.com", "Victim"));

        googleLogin("{\"credential\":\"cred\"}").andExpect(status().isOk());

        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"victim@x.com\",\"password\":\"admin123\"}"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void verifierErrorsReachTheClient() throws Exception {
        when(google.verify("bad")).thenThrow(new AppException(HttpStatus.UNAUTHORIZED,
                "INVALID_GOOGLE_TOKEN", "No se pudo verificar Google Login"));

        googleLogin("{\"credential\":\"bad\"}")
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("INVALID_GOOGLE_TOKEN"));
    }

    @Test
    void missingCredentialIs400() throws Exception {
        googleLogin("{}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.details[0].field").value("credential"))
            .andExpect(jsonPath("$.error.details[0].message").value("Credential de Google requerido"));
    }
}
```

- [ ] **Step 3: Run them and check they fail**

Run: `./mvnw -q test -Dtest='GoogleApiTokenVerifierTest,GoogleLoginServiceTest,GoogleLoginE2ETest'`
Expected: compilation error, package `auth.google` does not exist.

- [ ] **Step 4: Implement**

`auth/google/`, one file each:

```java
package com.alfredontdev.coffeevibes.auth.google;

public record GoogleIdentity(String googleId, String email, String name) {}
```

```java
package com.alfredontdev.coffeevibes.auth.google;

public interface GoogleTokenVerifier {
    GoogleIdentity verify(String credential);
}
```

```java
package com.alfredontdev.coffeevibes.auth.google;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.google")
public record GoogleProperties(String clientId) {}
```

```java
package com.alfredontdev.coffeevibes.auth.google;

import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class GoogleApiTokenVerifier implements GoogleTokenVerifier {

    private static final Logger log = LoggerFactory.getLogger(GoogleApiTokenVerifier.class);

    private final GoogleIdTokenVerifier verifier; // null when GOOGLE_CLIENT_ID is not set

    public GoogleApiTokenVerifier(GoogleProperties properties) {
        String clientId = properties.clientId();
        this.verifier = clientId == null || clientId.isBlank() ? null
                : new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance())
                        .setAudience(List.of(clientId))
                        .build();
    }

    @Override
    public GoogleIdentity verify(String credential) {
        if (verifier == null) {
            throw new AppException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "GOOGLE_AUTH_NOT_CONFIGURED", "Google Login no está configurado");
        }
        GoogleIdToken token;
        try {
            token = verifier.verify(credential);
        } catch (Exception e) { // parse, signature-fetch and crypto failures all mean "not verified"
            log.warn("Google token verification failed: {}", e.getClass().getSimpleName());
            throw unverifiable();
        }
        if (token == null) {
            throw unverifiable();
        }
        return toIdentity(token.getPayload());
    }

    static GoogleIdentity toIdentity(GoogleIdToken.Payload payload) {
        String sub = payload.getSubject();
        String email = payload.getEmail();
        if (sub == null || email == null || !Boolean.TRUE.equals(payload.getEmailVerified())) {
            throw invalid("Token de Google inválido");
        }
        Object name = payload.get("name");
        String displayName = name instanceof String s && !s.isEmpty() ? s : email.split("@")[0];
        return new GoogleIdentity(sub, email, displayName);
    }

    private static AppException unverifiable() {
        return invalid("No se pudo verificar Google Login");
    }

    private static AppException invalid(String message) {
        return new AppException(HttpStatus.UNAUTHORIZED, "INVALID_GOOGLE_TOKEN", message);
    }
}
```

`auth/dto/GoogleLoginRequest.java`:

```java
package com.alfredontdev.coffeevibes.auth.dto;

import jakarta.validation.constraints.NotEmpty;

public record GoogleLoginRequest(@NotEmpty(message = "Credential de Google requerido") String credential) {}
```

In `AuthService`: add imports for `GoogleLoginRequest`, `GoogleIdentity`, `GoogleTokenVerifier`; add the field `private final GoogleTokenVerifier google;` and the fourth constructor parameter; add these methods:

```java
    public AuthResponse googleLogin(GoogleLoginRequest request) {
        GoogleIdentity identity = google.verify(request.credential());
        try {
            return session(resolve(identity));
        } catch (DataIntegrityViolationException e) {
            return session(resolve(identity)); // a concurrent first login won: read what it wrote
        }
    }

    private User resolve(GoogleIdentity identity) {
        return users.findByGoogleId(identity.googleId())
                .orElseGet(() -> users.findByEmail(identity.email())
                        .map(existing -> link(existing, identity.googleId()))
                        .orElseGet(() -> create(identity)));
    }

    /**
     * Register does not verify emails, so whoever set this password may not own the address.
     * Google does prove ownership: drop the password so a pre-registered account cannot be kept.
     */
    private User link(User user, String googleId) {
        user.setGoogleId(googleId);
        user.setPassword(null);
        return users.saveAndFlush(user);
    }

    private User create(GoogleIdentity identity) {
        User user = new User(identity.email(), identity.name(), null);
        user.setGoogleId(identity.googleId());
        return users.saveAndFlush(user);
    }
```

In `AuthController`: import `GoogleLoginRequest` and add:

```java
    @PostMapping("/google")
    public ApiResponse<AuthResponse> google(@Valid @RequestBody GoogleLoginRequest request) {
        return ApiResponse.ok(service.googleLogin(request), "Login con Google exitoso");
    }
```

In `application.yml`, under the root `app:` key, after `jwt:`:

```yaml
  google:
    client-id: ${GOOGLE_CLIENT_ID:}
```

(`permitAll` for `POST /auth/google` was added in Task 3; `@ConfigurationPropertiesScan` on the application class registers `GoogleProperties`.)

- [ ] **Step 5: Run the tests**

Run: `./mvnw -q test -Dtest='GoogleApiTokenVerifierTest,GoogleLoginServiceTest,GoogleLoginE2ETest,AuthServiceTest,AuthE2ETest'`
Expected: 0 failures.

- [ ] **Step 6: Commit**

```bash
git add app/backend/pom.xml app/backend/src
git commit -m "feat(auth): add Google login with server-side id_token verification"
```

---

### Task 5: `GET /users`

**Files:**
- Create: `users/dto/UserListItem.java`, `users/service/UserService.java`, `users/controller/UserController.java`
- Modify: `shared/security/SecurityConfig.java`
- Test: `app/backend/src/test/java/com/alfredontdev/coffeevibes/users/{UserServiceTest,UserE2ETest}.java`

**Interfaces:**
- Consumes: `UserRepository.findAll(Sort)`, `UserRepository.findCounts()`, `UserCounts` (Task 1).
- Produces: `UserService.list(): List<UserListItem>`; `UserListItem(..., @JsonProperty("_count") Counts count)` with `record Counts(long orders, long addresses)`.

- [ ] **Step 1: Write the failing tests**

`UserServiceTest.java`:

```java
package com.alfredontdev.coffeevibes.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.users.dto.UserListItem;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserCounts;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import com.alfredontdev.coffeevibes.users.service.UserService;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock UserRepository users;
    @InjectMocks UserService service;

    private static User user(int id) {
        User u = new User("u" + id + "@x.com", "U" + id, "secret-hash");
        u.setId(id);
        u.setCreatedAt(LocalDateTime.of(2026, 1, 1, 10, 0));
        u.setUpdatedAt(LocalDateTime.of(2026, 1, 2, 10, 0));
        return u;
    }

    private static UserCounts counts(int id, long orders, long addresses) {
        return new UserCounts() {
            public Integer getUserId() { return id; }
            public Long getOrders() { return orders; }
            public Long getAddresses() { return addresses; }
        };
    }

    @Test
    void listKeepsNewestFirstAndAttachesCounts() {
        when(users.findAll(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))))
                .thenReturn(List.of(user(2), user(1)));
        when(users.findCounts()).thenReturn(List.of(counts(1, 3, 1)));

        List<UserListItem> result = service.list();

        assertThat(result).extracting(UserListItem::id).containsExactly(2, 1);
        assertThat(result.get(0).count()).isEqualTo(new UserListItem.Counts(0, 0));
        assertThat(result.get(1).count()).isEqualTo(new UserListItem.Counts(3, 1));
    }
}
```

`UserE2ETest.java`:

```java
package com.alfredontdev.coffeevibes.users;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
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
class UserE2ETest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;

    private String bearer(String role) {
        return "Bearer " + jwt.generateToken(1, "u@x.com", role);
    }

    @Test
    void adminGetsUsersNewestFirstWithCountsAndNoPassword() throws Exception {
        users.saveAndFlush(new User("first@x.com", "First", "h"));
        User second = users.saveAndFlush(new User("second@x.com", null, null));

        mvc.perform(get("/users").header("Authorization", bearer("ADMIN")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data[0].id").value(second.getId()))
            .andExpect(jsonPath("$.data[0].name").value((Object) null))
            .andExpect(jsonPath("$.data[0].updatedAt").isNotEmpty())
            .andExpect(jsonPath("$.data[0]._count.orders").value(0))
            .andExpect(jsonPath("$.data[0]._count.addresses").value(0))
            .andExpect(jsonPath("$.data[0].password").doesNotExist())
            .andExpect(jsonPath("$.data[1].email").value("first@x.com"));
    }

    @Test
    void customerIs403AndAnonymousIs401() throws Exception {
        mvc.perform(get("/users").header("Authorization", bearer("CUSTOMER")))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));

        mvc.perform(get("/users"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }
}
```

- [ ] **Step 2: Run them and check they fail**

Run: `./mvnw -q test -Dtest='UserServiceTest,UserE2ETest'`
Expected: compilation error, package `users.service` does not exist.

- [ ] **Step 3: Implement**

`users/dto/UserListItem.java`:

```java
package com.alfredontdev.coffeevibes.users.dto;

import com.alfredontdev.coffeevibes.users.entity.Role;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

public record UserListItem(
        Integer id,
        String email,
        String name,
        Role role,
        String phone,
        String googleId,
        Instant createdAt,
        Instant updatedAt,
        @JsonProperty("_count") Counts count) {

    public record Counts(long orders, long addresses) {}
}
```

`users/service/UserService.java`:

```java
package com.alfredontdev.coffeevibes.users.service;

import com.alfredontdev.coffeevibes.users.dto.UserListItem;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserCounts;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final UserRepository users;

    public UserService(UserRepository users) {
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<UserListItem> list() {
        List<User> all = users.findAll(NEWEST_FIRST);
        Map<Integer, UserCounts> counts = users.findCounts().stream()
                .collect(Collectors.toMap(UserCounts::getUserId, Function.identity()));
        return all.stream().map(u -> item(u, counts.get(u.getId()))).toList();
    }

    private static UserListItem item(User u, UserCounts c) {
        var count = c == null
                ? new UserListItem.Counts(0, 0)
                : new UserListItem.Counts(c.getOrders(), c.getAddresses());
        return new UserListItem(u.getId(), u.getEmail(), u.getName(), u.getRole(), u.getPhone(), u.getGoogleId(),
                u.getCreatedAt().toInstant(ZoneOffset.UTC), u.getUpdatedAt().toInstant(ZoneOffset.UTC), count);
    }
}
```

`users/controller/UserController.java`:

```java
package com.alfredontdev.coffeevibes.users.controller;

import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import com.alfredontdev.coffeevibes.users.dto.UserListItem;
import com.alfredontdev.coffeevibes.users.service.UserService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/users")
public class UserController {

    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<UserListItem>> list() {
        return ApiResponse.ok(service.list());
    }
}
```

In `SecurityConfig`, add before `.anyRequest().authenticated()`:

```java
                .requestMatchers("/users", "/users/**").hasRole("ADMIN")
```

- [ ] **Step 4: Run the tests**

Run: `./mvnw -q test -Dtest='UserServiceTest,UserE2ETest'`
Expected: 0 failures.

- [ ] **Step 5: Commit**

```bash
git add app/backend/src
git commit -m "feat(users): add admin user list with order and address counts"
```

---

### Task 6: Version, pending items and full verification

**Files:**
- Modify: `app/backend/pom.xml` (`<version>`), `shared/config/OpenApiConfig.java`, `docs/pendientes.md`

- [ ] **Step 1:** Change `2.0.0-alpha.1` to `2.0.0-alpha.2` in `pom.xml` and in `OpenApiConfig` (`.version("2.0.0-alpha.2")`).

- [ ] **Step 2: Run the whole suite**

Run: `./mvnw test`
Expected: `BUILD SUCCESS`, 0 failures, 0 errors. Record the test count.

- [ ] **Step 3: Commit**

```bash
git add app/backend/pom.xml app/backend/src
git commit -m "chore: bump backend version to 2.0.0-alpha.2"
```

- [ ] **Step 4: Review `docs/pendientes.md`** (rule in `CLAUDE.md`, section "Pendientes")

Check **every** open item against the current code. Then:
- Set "Última revisión" to the current date, "tras cerrar `users + auth`".
- The "Excepciones personalizadas" item: `UnauthorizedException` goes to "Resueltos" with the Task 2 commit hash; `BadRequestException` stays open (still no second use).
- Add under "Abiertos":
  - Accounts linked to Google by Express keep their password (the new rule applies only when linking). Review before cut-over.
  - No email verification, password recovery, refresh tokens or rate limiting on `/auth/*`. Out of migration scope; decide before production.
  - `seed.js` and the frontend still use role `OWNER`, removed by the migrations; `seed.js` would fail on that user. Legacy and frontend are not modified in this migration.
  - `GoogleApiTokenVerifier` has never verified a real Google token. Try it with the frontend before `2.0.0`.
  - Emails are case-sensitive, as in Express: `A@x.com` and `a@x.com` are two accounts.

- [ ] **Step 5: Commit**

```bash
git add docs/pendientes.md
git commit -m "docs: review pending items after users and auth"
```

---

## Spec coverage

| Spec requirement | Task |
|---|---|
| `User` entity, `Role` enum, timestamps, native count query | 1 |
| 72-byte BCrypt, Node `$2b$` hashes, `UnauthorizedException` | 2 |
| Register, login, `/me`, validation messages, `permitAll` | 3 |
| Google login, verifier interface, password removal on link, race | 4 |
| `GET /users`, `_count`, ADMIN in the filter chain | 5 |
| Version `2.0.0-alpha.2`, pending items | 6 |
