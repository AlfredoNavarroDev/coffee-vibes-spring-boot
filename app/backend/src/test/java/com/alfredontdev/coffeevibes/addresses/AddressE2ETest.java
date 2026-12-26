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
        mvc.perform(get("/addresses/" + id).header("Authorization",
                        "Bearer " + jwt.generateToken(stranger.getId(), stranger.getEmail(), "ADMIN")))
                .andExpect(status().isForbidden());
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
