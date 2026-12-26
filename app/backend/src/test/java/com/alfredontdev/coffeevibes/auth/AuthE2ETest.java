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
