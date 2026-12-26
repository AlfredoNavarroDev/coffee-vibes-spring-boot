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
