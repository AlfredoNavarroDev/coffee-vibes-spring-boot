# Módulo `addresses` Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Migrar las direcciones de Express a Spring Boot con el mismo contrato de API.

**Architecture:** Paquete `addresses/` (entity, repository, service, controller, dto). Toda escritura bloquea primero la fila del usuario, para que dos peticiones no puedan dejar dos direcciones default ni pisarse.

**Tech Stack:** Java 21, Spring Boot 4.2.1, Spring Data JPA, Bean Validation, JUnit 5, Mockito, MockMvc, Testcontainers.

**Spec:** `docs/superpowers/specs/2026-12-26-addresses-module-design.md`

## Global Constraints

- Antes de escribir Java, invocar las skills `spring-boot-pro` y `ponytail`.
- TDD: el test falla antes de implementar.
- Sin migraciones nuevas ni dependencias nuevas. No se modifican `app/frontend` ni `app/legacy-backend-express`.
- Mensajes en español literales, sin tildes: `Direccion creada`, `Direccion actualizada`, `Direccion eliminada`, `Direccion no encontrada`, `ID invalido`, `Calle requerida`, `Ciudad requerida`, `Calle no puede estar vacia`, `Ciudad no puede estar vacia`.
- Commits en formato Conventional Commits, sin `Co-Authored-By` ni líneas de atribución. Sin push, merge ni tag.
- Versión `3.0.0-alpha.3`.
- Docker debe estar corriendo.

Los comandos se ejecutan en Git Bash desde `app/backend`, con:

```bash
export JAVA_HOME='C:\Users\Alfredo\.jdks\corretto-21.0.12'
```

Las rutas abreviadas `M/` y `T/` equivalen a `app/backend/src/main/java/com/alfredontdev/coffeevibes/` y `app/backend/src/test/java/com/alfredontdev/coffeevibes/`.

---

### Task 1: Entidad, repositorio y bloqueo de usuario

**Files:**
- Create: `M/addresses/entity/Address.java`
- Create: `M/addresses/repository/AddressRepository.java`
- Modify: `M/users/repository/UserRepository.java`
- Test: `T/addresses/AddressRepositoryTest.java`

**Interfaces:**
- Produces: `Address(Integer userId, String street, String city, String reference, boolean isDefault)`, con getters y setters de Lombok (`isDefault()`, `setDefault(boolean)`).
- Produces: `AddressRepository.findByUserIdOrderByIdDesc(Integer userId)` y `int unsetDefault(Integer userId, Integer keepId)`.
- Produces: `Optional<User> UserRepository.lockById(Integer id)`.

- [ ] **Step 1: Escribir el test que falla**

```java
package com.alfredontdev.coffeevibes.addresses;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.addresses.entity.Address;
import com.alfredontdev.coffeevibes.addresses.repository.AddressRepository;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import jakarta.persistence.EntityManager;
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
class AddressRepositoryTest {

    @Autowired AddressRepository addresses;
    @Autowired UserRepository users;
    @Autowired EntityManager em;

    private Integer newUser(String email) {
        return users.saveAndFlush(new User(email, "U", "h")).getId();
    }

    private Integer newAddress(Integer userId, String street, boolean isDefault) {
        return addresses.saveAndFlush(new Address(userId, street, "Lima", null, isDefault)).getId();
    }

    @Test
    void listsOnlyTheUsersAddressesNewestFirst() {
        Integer mine = newUser("a@x.com");
        Integer older = newAddress(mine, "Uno", false);
        Integer newer = newAddress(mine, "Dos", false);
        newAddress(newUser("b@x.com"), "Ajena", false);

        assertThat(addresses.findByUserIdOrderByIdDesc(mine))
                .extracting(Address::getId)
                .containsExactly(newer, older);
    }

    @Test
    void unsetDefaultTouchesOnlyThatUser() {
        Integer mine = newUser("a@x.com");
        Integer other = newUser("b@x.com");
        Integer mineDefault = newAddress(mine, "Uno", true);
        Integer otherDefault = newAddress(other, "Dos", true);

        int changed = addresses.unsetDefault(mine, 0);
        em.clear();

        assertThat(changed).isEqualTo(1);
        assertThat(addresses.findById(mineDefault).orElseThrow().isDefault()).isFalse();
        assertThat(addresses.findById(otherDefault).orElseThrow().isDefault()).isTrue();
    }

    @Test
    void unsetDefaultSkipsTheAddressBeingEdited() {
        Integer mine = newUser("a@x.com");
        Integer kept = newAddress(mine, "Uno", true);

        assertThat(addresses.unsetDefault(mine, kept)).isZero();
        em.clear();

        assertThat(addresses.findById(kept).orElseThrow().isDefault()).isTrue();
    }

    @Test
    void lockByIdReturnsTheUser() {
        Integer id = newUser("a@x.com");

        assertThat(users.lockById(id)).map(User::getEmail).contains("a@x.com");
        assertThat(users.lockById(id + 1000)).isEmpty();
    }
}
```

- [ ] **Step 2: Comprobar que falla**

Run: `./mvnw -q test -Dtest=AddressRepositoryTest`
Expected: error de compilación, no existe `Address`.

- [ ] **Step 3: Implementar**

`M/addresses/entity/Address.java`:

```java
package com.alfredontdev.coffeevibes.addresses.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** "createdAt" is not mapped: the API never exposes it and the column has a database default. */
@Entity
@Getter
@Setter
@NoArgsConstructor
public class Address {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, updatable = false)
    private Integer userId;

    @Column(nullable = false)
    private String street;

    @Column(nullable = false)
    private String city;

    private String reference;

    @Column(name = "isDefault", nullable = false)
    private boolean isDefault;

    public Address(Integer userId, String street, String city, String reference, boolean isDefault) {
        this.userId = userId;
        this.street = street;
        this.city = city;
        this.reference = reference;
        this.isDefault = isDefault;
    }
}
```

`M/addresses/repository/AddressRepository.java`:

```java
package com.alfredontdev.coffeevibes.addresses.repository;

import com.alfredontdev.coffeevibes.addresses.entity.Address;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AddressRepository extends JpaRepository<Address, Integer> {

    List<Address> findByUserIdOrderByIdDesc(Integer userId);

    /**
     * Runs immediately, before any pending insert or update, because the one-default index is not deferrable.
     * {@code keepId} is the address being edited; pass 0 to unset every default (ids start at 1).
     */
    @Modifying
    @Query("update Address a set a.isDefault = false "
            + "where a.userId = :userId and a.isDefault = true and a.id <> :keepId")
    int unsetDefault(@Param("userId") Integer userId, @Param("keepId") Integer keepId);
}
```

En `M/users/repository/UserRepository.java`, agregar los imports `jakarta.persistence.LockModeType` y `org.springframework.data.jpa.repository.Lock`, y este método:

```java
    /** Serializes writes to a user's addresses until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> lockById(@Param("id") Integer id);
```

- [ ] **Step 4: Comprobar que pasa**

Run: `./mvnw -q test -Dtest=AddressRepositoryTest`
Expected: 4 tests, 0 fallos.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/alfredontdev/coffeevibes/addresses src/main/java/com/alfredontdev/coffeevibes/users/repository/UserRepository.java src/test/java/com/alfredontdev/coffeevibes/addresses
git commit -m "feat(addresses): add address entity, repository and user row lock"
```

---

### Task 2: Servicio, DTOs y `ForbiddenException`

**Files:**
- Create: `M/shared/error/ForbiddenException.java`
- Create: `M/addresses/dto/CreateAddressRequest.java`, `UpdateAddressRequest.java`, `AddressResponse.java`
- Create: `M/addresses/service/AddressService.java`
- Test: `T/addresses/AddressServiceTest.java`

**Interfaces:**
- Consumes: lo que produce la Task 1.
- Produces: `CreateAddressRequest(String street, String city, String reference, Boolean isDefault)`, `UpdateAddressRequest(String street, String city, String reference, Boolean isDefault)`, `AddressResponse(Integer id, Integer userId, String street, String city, String reference, boolean isDefault)`.
- Produces: `AddressService.list(Integer userId)`, `get(Integer id, Integer userId)`, `create(Integer userId, CreateAddressRequest)`, `update(Integer id, Integer userId, UpdateAddressRequest)`, `void delete(Integer id, Integer userId)`.

- [ ] **Step 1: Escribir el test que falla**

```java
package com.alfredontdev.coffeevibes.addresses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.addresses.dto.AddressResponse;
import com.alfredontdev.coffeevibes.addresses.dto.CreateAddressRequest;
import com.alfredontdev.coffeevibes.addresses.dto.UpdateAddressRequest;
import com.alfredontdev.coffeevibes.addresses.entity.Address;
import com.alfredontdev.coffeevibes.addresses.repository.AddressRepository;
import com.alfredontdev.coffeevibes.addresses.service.AddressService;
import com.alfredontdev.coffeevibes.shared.error.ForbiddenException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AddressServiceTest {

    private static final int OWNER = 1;
    private static final int STRANGER = 2;

    @Mock AddressRepository addresses;
    @Mock UserRepository users;
    @InjectMocks AddressService service;

    private static Address address(boolean isDefault) {
        Address a = new Address(OWNER, "Calle", "Lima", "Piso 3", isDefault);
        a.setId(10);
        return a;
    }

    private void saveReturnsArgument() {
        when(addresses.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void listMapsEveryAddress() {
        when(addresses.findByUserIdOrderByIdDesc(OWNER)).thenReturn(List.of(address(true)));

        assertThat(service.list(OWNER))
                .containsExactly(new AddressResponse(10, OWNER, "Calle", "Lima", "Piso 3", true));
    }

    @Test
    void missingAddressIsNotFound() {
        when(addresses.findById(10)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(10, OWNER))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Direccion no encontrada");
    }

    @Test
    void someoneElsesAddressIsForbiddenForEveryAction() {
        when(addresses.findById(10)).thenReturn(Optional.of(address(false)));
        UpdateAddressRequest change = new UpdateAddressRequest("Otra", null, null, true);

        assertThatThrownBy(() -> service.get(10, STRANGER))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("No tienes permiso para acceder a esta direccion");
        assertThatThrownBy(() -> service.update(10, STRANGER, change))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("No tienes permiso para modificar esta direccion");
        assertThatThrownBy(() -> service.delete(10, STRANGER))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("No tienes permiso para eliminar esta direccion");
        verify(addresses, never()).unsetDefault(anyInt(), anyInt());
        verify(addresses, never()).delete(any());
    }

    @Test
    void createDefaultsToNotDefaultAndBlankReferenceToNull() {
        saveReturnsArgument();

        AddressResponse created = service.create(OWNER, new CreateAddressRequest("Calle", "Lima", "", null));

        assertThat(created.isDefault()).isFalse();
        assertThat(created.reference()).isNull();
        assertThat(created.userId()).isEqualTo(OWNER);
        verify(addresses, never()).unsetDefault(anyInt(), anyInt());
    }

    @Test
    void createAsDefaultLocksThenUnsetsThenInserts() {
        saveReturnsArgument();

        service.create(OWNER, new CreateAddressRequest("Calle", "Lima", null, true));

        InOrder order = inOrder(users, addresses);
        order.verify(users).lockById(OWNER);
        order.verify(addresses).unsetDefault(OWNER, 0);
        order.verify(addresses).save(any());
    }

    @Test
    void updateLocksBeforeLoadingAndKeepsAbsentFields() {
        Address stored = address(false);
        when(addresses.findById(10)).thenReturn(Optional.of(stored));

        AddressResponse updated = service.update(10, OWNER, new UpdateAddressRequest("Nueva", null, null, true));

        assertThat(updated).isEqualTo(new AddressResponse(10, OWNER, "Nueva", "Lima", "Piso 3", true));
        InOrder order = inOrder(users, addresses);
        order.verify(users).lockById(OWNER);
        order.verify(addresses).findById(10);
        order.verify(addresses).unsetDefault(OWNER, 10);
    }

    @Test
    void updateCanClearReferenceAndRemoveTheDefaultFlag() {
        when(addresses.findById(10)).thenReturn(Optional.of(address(true)));

        AddressResponse updated = service.update(10, OWNER, new UpdateAddressRequest(null, null, "", false));

        assertThat(updated.reference()).isEmpty();
        assertThat(updated.isDefault()).isFalse();
        verify(addresses, never()).unsetDefault(anyInt(), anyInt());
    }

    @Test
    void deleteLocksThenRemoves() {
        Address stored = address(true);
        when(addresses.findById(10)).thenReturn(Optional.of(stored));

        service.delete(10, OWNER);

        InOrder order = inOrder(users, addresses);
        order.verify(users).lockById(OWNER);
        order.verify(addresses).delete(stored);
    }
}
```

- [ ] **Step 2: Comprobar que falla**

Run: `./mvnw -q test -Dtest=AddressServiceTest`
Expected: error de compilación, no existe `AddressService`.

- [ ] **Step 3: Implementar**

`M/shared/error/ForbiddenException.java`:

```java
package com.alfredontdev.coffeevibes.shared.error;

import org.springframework.http.HttpStatus;

public class ForbiddenException extends AppException {
    public ForbiddenException(String message) {
        super(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }
}
```

`M/addresses/dto/CreateAddressRequest.java`:

```java
package com.alfredontdev.coffeevibes.addresses.dto;

import jakarta.validation.constraints.NotBlank;

public record CreateAddressRequest(
        @NotBlank(message = "Calle requerida") String street,
        @NotBlank(message = "Ciudad requerida") String city,
        String reference,
        Boolean isDefault) {}
```

`M/addresses/dto/UpdateAddressRequest.java`:

```java
package com.alfredontdev.coffeevibes.addresses.dto;

import jakarta.validation.constraints.Pattern;

/** Partial update: a null field means "no change". */
public record UpdateAddressRequest(
        @Pattern(regexp = "(?s).*\\S.*", message = "Calle no puede estar vacia") String street,
        @Pattern(regexp = "(?s).*\\S.*", message = "Ciudad no puede estar vacia") String city,
        String reference,
        Boolean isDefault) {}
```

`M/addresses/dto/AddressResponse.java`:

```java
package com.alfredontdev.coffeevibes.addresses.dto;

import com.alfredontdev.coffeevibes.addresses.entity.Address;

public record AddressResponse(
        Integer id, Integer userId, String street, String city, String reference, boolean isDefault) {

    public static AddressResponse from(Address a) {
        return new AddressResponse(
                a.getId(), a.getUserId(), a.getStreet(), a.getCity(), a.getReference(), a.isDefault());
    }
}
```

`M/addresses/service/AddressService.java`:

```java
package com.alfredontdev.coffeevibes.addresses.service;

import com.alfredontdev.coffeevibes.addresses.dto.AddressResponse;
import com.alfredontdev.coffeevibes.addresses.dto.CreateAddressRequest;
import com.alfredontdev.coffeevibes.addresses.dto.UpdateAddressRequest;
import com.alfredontdev.coffeevibes.addresses.entity.Address;
import com.alfredontdev.coffeevibes.addresses.repository.AddressRepository;
import com.alfredontdev.coffeevibes.shared.error.ForbiddenException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every write locks the user row before reading the address: Hibernate updates all columns, so a write
 * based on a stale read could restore an old default flag.
 */
@Service
public class AddressService {

    private final AddressRepository addresses;
    private final UserRepository users;

    public AddressService(AddressRepository addresses, UserRepository users) {
        this.addresses = addresses;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<AddressResponse> list(Integer userId) {
        return addresses.findByUserIdOrderByIdDesc(userId).stream().map(AddressResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public AddressResponse get(Integer id, Integer userId) {
        return AddressResponse.from(owned(id, userId, "acceder a"));
    }

    @Transactional
    public AddressResponse create(Integer userId, CreateAddressRequest request) {
        users.lockById(userId);
        boolean isDefault = Boolean.TRUE.equals(request.isDefault());
        if (isDefault) {
            addresses.unsetDefault(userId, 0);
        }
        String reference = request.reference() == null || request.reference().isEmpty()
                ? null : request.reference();
        return AddressResponse.from(addresses.save(
                new Address(userId, request.street(), request.city(), reference, isDefault)));
    }

    @Transactional
    public AddressResponse update(Integer id, Integer userId, UpdateAddressRequest request) {
        users.lockById(userId);
        Address address = owned(id, userId, "modificar");
        if (Boolean.TRUE.equals(request.isDefault())) {
            addresses.unsetDefault(userId, id);
        }
        if (request.street() != null) address.setStreet(request.street());
        if (request.city() != null) address.setCity(request.city());
        if (request.reference() != null) address.setReference(request.reference());
        if (request.isDefault() != null) address.setDefault(request.isDefault());
        return AddressResponse.from(address);
    }

    @Transactional
    public void delete(Integer id, Integer userId) {
        users.lockById(userId);
        addresses.delete(owned(id, userId, "eliminar"));
    }

    private Address owned(Integer id, Integer userId, String action) {
        Address address = addresses.findById(id)
                .orElseThrow(() -> new NotFoundException("Direccion no encontrada"));
        if (!address.getUserId().equals(userId)) {
            throw new ForbiddenException("No tienes permiso para " + action + " esta direccion");
        }
        return address;
    }
}
```

- [ ] **Step 4: Comprobar que pasa**

Run: `./mvnw -q test -Dtest=AddressServiceTest`
Expected: 8 tests, 0 fallos.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/alfredontdev/coffeevibes/addresses src/main/java/com/alfredontdev/coffeevibes/shared/error/ForbiddenException.java src/test/java/com/alfredontdev/coffeevibes/addresses/AddressServiceTest.java
git commit -m "feat(addresses): add address service with ownership and default rules"
```

---

### Task 3: Controller, e2e y concurrencia

**Files:**
- Create: `M/addresses/controller/AddressController.java`
- Test: `T/addresses/AddressE2ETest.java`, `T/addresses/AddressConcurrencyE2ETest.java`

**Interfaces:**
- Consumes: `AddressService` y los DTOs de la Task 2; `AuthenticatedUser(Integer id, String email, String role)`; `ApiResponse.ok(data)`, `ApiResponse.ok(data, message)`, `ApiResponse.message(message)`.

`SecurityConfig` no cambia: `anyRequest().authenticated()` ya protege `/addresses`.

Estos tests no son `@Transactional`: el `UPDATE` masivo y los commits tienen que comportarse como en producción, donde cada petición tiene su propia transacción. Por eso limpian lo que crean.

- [ ] **Step 1: Escribir los tests que fallan**

`T/addresses/AddressE2ETest.java`:

```java
package com.alfredontdev.coffeevibes.addresses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Not @Transactional: each request must commit on its own, as in production. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class AddressE2ETest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;

    private User owner;
    private User stranger;

    @BeforeEach
    void setUp() {
        owner = users.save(new User("address-owner@x.com", "O", "h"));
        stranger = users.save(new User("address-stranger@x.com", "S", "h"));
    }

    @AfterEach
    void cleanUp() {
        for (User u : new User[] {owner, stranger}) {
            jdbc.update("delete from \"Order\" where \"userId\" = ?", u.getId());
            jdbc.update("delete from \"Address\" where \"userId\" = ?", u.getId());
            users.deleteById(u.getId());
        }
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return request.header("Authorization",
                "Bearer " + jwt.generateToken(user.getId(), user.getEmail(), "CUSTOMER"));
    }

    private MockHttpServletRequestBuilder withBody(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private int create(String body) throws Exception {
        String json = mvc.perform(as(owner, withBody(post("/addresses"), body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.data.id");
    }

    @Test
    void createReturns201WithTheExpressShape() throws Exception {
        mvc.perform(as(owner, withBody(post("/addresses"),
                        "{\"street\":\"Av. Uno\",\"city\":\"Lima\",\"userId\":" + stranger.getId() + ",\"id\":999}")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").value("Direccion creada"))
                .andExpect(jsonPath("$.data.userId").value(owner.getId()))
                .andExpect(jsonPath("$.data.street").value("Av. Uno"))
                .andExpect(jsonPath("$.data.reference").value((Object) null))
                .andExpect(jsonPath("$.data.isDefault").value(false))
                .andExpect(jsonPath("$.data.createdAt").doesNotExist());
    }

    @Test
    void listsOwnAddressesNewestFirstAndGetsOne() throws Exception {
        int first = create("{\"street\":\"Uno\",\"city\":\"Lima\"}");
        int second = create("{\"street\":\"Dos\",\"city\":\"Lima\"}");

        mvc.perform(as(owner, get("/addresses")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(second))
                .andExpect(jsonPath("$.data[1].id").value(first));
        mvc.perform(as(owner, get("/addresses/" + first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.street").value("Uno"));
        mvc.perform(as(stranger, get("/addresses")))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void aNewDefaultReplacesThePreviousOne() throws Exception {
        int first = create("{\"street\":\"Uno\",\"city\":\"Lima\",\"isDefault\":true}");
        int second = create("{\"street\":\"Dos\",\"city\":\"Lima\",\"isDefault\":true}");

        mvc.perform(as(owner, get("/addresses/" + first))).andExpect(jsonPath("$.data.isDefault").value(false));

        mvc.perform(as(owner, withBody(put("/addresses/" + first), "{\"isDefault\":true}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Direccion actualizada"))
                .andExpect(jsonPath("$.data.street").value("Uno"))
                .andExpect(jsonPath("$.data.isDefault").value(true));
        mvc.perform(as(owner, get("/addresses/" + second))).andExpect(jsonPath("$.data.isDefault").value(false));

        mvc.perform(as(owner, withBody(put("/addresses/" + first), "{\"isDefault\":true}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isDefault").value(true));
    }

    @Test
    void deleteKeepsTheOrderAndItsCopyOfTheAddress() throws Exception {
        int id = create("{\"street\":\"Uno\",\"city\":\"Lima\"}");
        jdbc.update("insert into \"Order\" (\"userId\", \"addressId\", \"deliveryType\", \"deliveryStreet\", "
                + "\"deliveryCity\", \"subtotal\", \"total\", \"updatedAt\") "
                + "values (?, ?, 'DELIVERY', 'Uno', 'Lima', 1, 1, now())", owner.getId(), id);

        mvc.perform(as(owner, delete("/addresses/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Direccion eliminada"))
                .andExpect(jsonPath("$.data").doesNotExist());

        assertThat(jdbc.queryForMap("select \"addressId\", \"deliveryStreet\" from \"Order\" where \"userId\" = ?",
                owner.getId()))
                .containsEntry("addressId", null)
                .containsEntry("deliveryStreet", "Uno");
    }

    @Test
    void missingIs404AndSomeoneElsesIs403() throws Exception {
        int id = create("{\"street\":\"Uno\",\"city\":\"Lima\"}");

        mvc.perform(as(owner, get("/addresses/2147483647")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.message").value("Direccion no encontrada"));
        mvc.perform(as(stranger, get("/addresses/" + id)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.error.message").value("No tienes permiso para acceder a esta direccion"));
        mvc.perform(as(stranger, withBody(put("/addresses/" + id), "{\"street\":\"X\"}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(stranger, delete("/addresses/" + id)))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidInputIs400() throws Exception {
        mvc.perform(as(owner, withBody(post("/addresses"), "{\"street\":\"   \"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.details[?(@.field == 'street')].message").value("Calle requerida"))
                .andExpect(jsonPath("$.error.details[?(@.field == 'city')].message").value("Ciudad requerida"));
        mvc.perform(as(owner, withBody(put("/addresses/1"), "{\"street\":\"\",\"city\":\" \"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details[?(@.field == 'street')].message")
                        .value("Calle no puede estar vacia"))
                .andExpect(jsonPath("$.error.details[?(@.field == 'city')].message")
                        .value("Ciudad no puede estar vacia"));
        mvc.perform(as(owner, get("/addresses/abc")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.details[0].field").value("id"))
                .andExpect(jsonPath("$.error.details[0].message").value("ID invalido"));
    }

    @Test
    void anonymousIs401() throws Exception {
        mvc.perform(get("/addresses"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    void theUserListCountsAddresses() throws Exception {
        create("{\"street\":\"Uno\",\"city\":\"Lima\"}");

        mvc.perform(get("/users").header("Authorization", "Bearer " + jwt.generateToken(1, "a@x.com", "ADMIN")))
                .andExpect(jsonPath("$.data[?(@.id == " + owner.getId() + ")]._count.addresses").value(1));
    }
}
```

`T/addresses/AddressConcurrencyE2ETest.java`:

```java
package com.alfredontdev.coffeevibes.addresses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.alfredontdev.coffeevibes.addresses.entity.Address;
import com.alfredontdev.coffeevibes.addresses.repository.AddressRepository;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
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

/** Not @Transactional on purpose: the race only exists across real, concurrent transactions. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class AddressConcurrencyE2ETest {

    private static final int THREADS = 4;
    private static final int ROUNDS = 5;

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired AddressRepository addresses;
    @Autowired UserRepository users;

    private User user;
    private String bearer;

    @BeforeEach
    void setUp() {
        user = users.save(new User("address-race@x.com", "R", "h"));
        bearer = "Bearer " + jwt.generateToken(user.getId(), user.getEmail(), "CUSTOMER");
    }

    @AfterEach
    void cleanUp() {
        addresses.deleteAll(addresses.findByUserIdOrderByIdDesc(user.getId()));
        users.deleteById(user.getId());
    }

    private List<Integer> simultaneously(List<MockHttpServletRequestBuilder> requests) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        try {
            CyclicBarrier barrier = new CyclicBarrier(requests.size());
            List<Future<Integer>> results = new ArrayList<>();
            for (MockHttpServletRequestBuilder request : requests) {
                results.add(pool.submit(() -> {
                    barrier.await();
                    return mvc.perform(request.header("Authorization", bearer)
                                    .contentType(MediaType.APPLICATION_JSON))
                            .andReturn().getResponse().getStatus();
                }));
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : results) statuses.add(f.get());
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private List<Integer> defaultIds() {
        return addresses.findByUserIdOrderByIdDesc(user.getId()).stream()
                .filter(Address::isDefault).map(Address::getId).toList();
    }

    @Test
    void concurrentDefaultCreatesAllSucceedAndLeaveOneDefault() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            List<MockHttpServletRequestBuilder> requests = new ArrayList<>();
            for (int t = 0; t < THREADS; t++) {
                requests.add(post("/addresses")
                        .content("{\"street\":\"Calle\",\"city\":\"Lima\",\"isDefault\":true}"));
            }

            assertThat(simultaneously(requests)).as("round %d", round).containsOnly(201);
            assertThat(defaultIds()).as("round %d defaults", round).hasSize(1);
        }
    }

    @Test
    void editingTheDefaultWhileMovingItDoesNotBringItBack() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            addresses.deleteAll(addresses.findByUserIdOrderByIdDesc(user.getId()));
            Integer old = addresses.save(new Address(user.getId(), "Uno", "Lima", null, true)).getId();
            Integer next = addresses.save(new Address(user.getId(), "Dos", "Lima", null, false)).getId();

            List<Integer> statuses = simultaneously(List.of(
                    put("/addresses/" + old).content("{\"street\":\"Editada\"}"),
                    put("/addresses/" + next).content("{\"isDefault\":true}")));

            assertThat(statuses).as("round %d", round).containsOnly(200);
            assertThat(defaultIds()).as("round %d defaults", round).containsExactly(next);
        }
    }
}
```

- [ ] **Step 2: Comprobar que fallan**

Run: `./mvnw -q test -Dtest='AddressE2ETest,AddressConcurrencyE2ETest'`
Expected: fallan con 404 en `/addresses`, que todavía no existe.

- [ ] **Step 3: Implementar**

`M/addresses/controller/AddressController.java`:

```java
package com.alfredontdev.coffeevibes.addresses.controller;

import com.alfredontdev.coffeevibes.addresses.dto.AddressResponse;
import com.alfredontdev.coffeevibes.addresses.dto.CreateAddressRequest;
import com.alfredontdev.coffeevibes.addresses.dto.UpdateAddressRequest;
import com.alfredontdev.coffeevibes.addresses.service.AddressService;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import com.alfredontdev.coffeevibes.shared.error.ErrorResponse;
import com.alfredontdev.coffeevibes.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/addresses")
public class AddressController {

    private final AddressService service;

    public AddressController(AddressService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<AddressResponse>> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.list(user.id()));
    }

    @GetMapping("/{id}")
    public ApiResponse<AddressResponse> get(@PathVariable Integer id,
                                            @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.get(id, user.id()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AddressResponse> create(@Valid @RequestBody CreateAddressRequest request,
                                               @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.create(user.id(), request), "Direccion creada");
    }

    @PutMapping("/{id}")
    public ApiResponse<AddressResponse> update(@PathVariable Integer id,
                                               @Valid @RequestBody UpdateAddressRequest request,
                                               @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.update(id, user.id(), request), "Direccion actualizada");
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Integer id,
                                    @AuthenticationPrincipal AuthenticatedUser user) {
        service.delete(id, user.id());
        return ApiResponse.message("Direccion eliminada");
    }

    /** Express words this differently for addresses than the global handler does. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorResponse> handleBadId(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.badRequest().body(ErrorResponse.of("VALIDATION_ERROR", "Datos inválidos",
                List.of(new ErrorResponse.Detail(e.getName(), "ID invalido"))));
    }
}
```

- [ ] **Step 4: Comprobar que pasan y que los tests de concurrencia detectan la falta del bloqueo**

Run: `./mvnw -q test -Dtest='Address*'`
Expected: todos pasan.

Luego comentar temporalmente las tres llamadas `users.lockById(userId);` de `AddressService`, ejecutar `./mvnw -q test -Dtest=AddressConcurrencyE2ETest`, comprobar que al menos un test falla y restaurar las llamadas. Si ninguno falla, informarlo en el reporte de la tarea.

- [ ] **Step 5: Ejecutar toda la suite**

Run: `./mvnw -q test`
Expected: 0 fallos, 0 errores.

- [ ] **Step 6: Commit**

```bash
git add src/main/java/com/alfredontdev/coffeevibes/addresses/controller src/test/java/com/alfredontdev/coffeevibes/addresses
git commit -m "feat(addresses): expose address endpoints"
```

---

### Task 4: Versión y documentación

**Files:**
- Modify: `app/backend/pom.xml`, `M/shared/config/OpenApiConfig.java`
- Modify: `README.md`, `docs/pendientes.md`, `CLAUDE.md`

- [ ] **Step 1: Subir la versión**

En `pom.xml` (línea 13) y en `OpenApiConfig.java` (línea 17), cambiar `3.0.0-alpha.2.1` por `3.0.0-alpha.3`.

```bash
git add pom.xml src/main/java/com/alfredontdev/coffeevibes/shared/config/OpenApiConfig.java
git commit -m "chore: bump backend version to 3.0.0-alpha.3"
```

- [ ] **Step 2: Actualizar `README.md`**

- Versión actual: `3.0.0-alpha.3`.
- Fila de la etapa 4: ``| 4 | `addresses`: direcciones de entrega y dirección por defecto | Completada |``
- La frase posterior a la tabla pasa a: "El backend Spring todavía no expone pedidos ni pagos, así que el flujo de compra del frontend no funciona completo contra él." El resto del párrafo se conserva.
- En el árbol de carpetas, después de `catalog/`: `│   │       ├── addresses/         # Direcciones de entrega`
- En la tabla de la API, después de `GET /auth/me`:

```markdown
| `GET /addresses`, `/addresses/{id}`, `POST /addresses`, `PUT` y `DELETE /addresses/{id}` | Autenticado, solo las propias |
```

- [ ] **Step 3: Actualizar `docs/pendientes.md`**

Comprobar cada ítem abierto contra el código. Además:

- Eliminar la sección "Para la etapa `addresses`" y agregar en "Resueltos", con el hash corto del commit que cerró cada uno:
  - Desmarcar y marcar la default en la misma transacción, con la carrera cubierta.
  - El `UPDATE` previo se ejecuta antes del insert o update.
  - Calle y ciudad validadas en el DTO.
  - La respuesta no expone `createdAt`.
- En "Diferencias de contrato aceptadas", agregar:

```markdown
- **Direcciones:** calle o ciudad solo con espacios responde 400, `userId` e `id` en el cuerpo se ignoran y `"reference": null` en `PUT` no cambia nada (Express respondía 400).
```

- En "Calidad y robustez", actualizar el ítem de `deleteAll()`: los tests de `addresses` limpian solo lo que crean, los de `catalog` siguen usando `deleteAll()` y deben cambiarse en `orders`, cuando haya filas con FK a productos.
- Actualizar "Última revisión" a la fecha del día y "tras cerrar `addresses`".

- [ ] **Step 4: Actualizar `CLAUDE.md`**

En "Orden de migración", reemplazar la línea `4. addresses → 5. orders → 6. payments. ...` por:

```markdown
4. **addresses** — Plan 5 (`2026-12-26-plan-5-addresses.md`): direcciones de entrega. **Listo.**
5. orders → 6. payments. Cada una tendrá su propio plan, escrito cuando la anterior esté lista.
```

En "Convenciones", en la línea de excepciones propias, agregar `ForbiddenException` a la lista.

- [ ] **Step 5: Verificar y commit**

Run: `./mvnw -q test`
Expected: 0 fallos, 0 errores.

```bash
git add ../../README.md ../../docs/pendientes.md ../../CLAUDE.md
git commit -m "docs: document the addresses module"
```
