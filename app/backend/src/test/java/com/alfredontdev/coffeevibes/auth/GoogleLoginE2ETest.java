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
