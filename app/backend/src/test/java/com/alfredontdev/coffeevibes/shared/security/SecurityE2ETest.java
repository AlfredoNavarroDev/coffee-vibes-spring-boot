package com.alfredontdev.coffeevibes.shared.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import({PostgresTestContainerConfig.class, SecurityE2ETest.Probes.class})
class SecurityE2ETest {

    @TestConfiguration
    static class Probes {
        @RestController
        static class ProbeController {
            @GetMapping("/secure-probe")
            String secure() { return "ok"; }

            @GetMapping("/admin-probe")
            @PreAuthorize("hasRole('ADMIN')")
            String admin() { return "admin"; }
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;

    private String bearer(String role) {
        return "Bearer " + jwt.generateToken(1, "u@x.com", role);
    }

    @Test
    void missingTokenIs401WithExpressMessage() throws Exception {
        mvc.perform(get("/secure-probe"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"))
            .andExpect(jsonPath("$.error.message").value("Token no proporcionado"));
    }

    @Test
    void invalidTokenIs401() throws Exception {
        mvc.perform(get("/secure-probe").header("Authorization", "Bearer basura"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.message").value("Token inválido o expirado"));
    }

    @Test
    void validTokenPasses() throws Exception {
        mvc.perform(get("/secure-probe").header("Authorization", bearer("CUSTOMER")))
            .andExpect(status().isOk());
    }

    @Test
    void customerOnAdminRouteIs403() throws Exception {
        mvc.perform(get("/admin-probe").header("Authorization", bearer("CUSTOMER")))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
            .andExpect(jsonPath("$.error.message").value("No tienes permisos para esta acción"));
    }

    @Test
    void adminOnAdminRouteIs200() throws Exception {
        mvc.perform(get("/admin-probe").header("Authorization", bearer("ADMIN")))
            .andExpect(status().isOk());
    }

    @Test
    void corsAllowsConfiguredOriginWithCredentials() throws Exception {
        mvc.perform(options("/secure-probe")
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "GET"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
            .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:3000.evil.com", "http://localhost:30001"})
    void corsRejectsOriginsThatOnlyStartLikeAConfiguredOne(String origin) throws Exception {
        mvc.perform(options("/secure-probe")
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "GET"))
            .andExpect(status().isForbidden());
    }

    @Test
    void corsRejectsUnknownOrigin() throws Exception {
        mvc.perform(options("/secure-probe")
                .header("Origin", "http://evil.com")
                .header("Access-Control-Request-Method", "GET"))
            .andExpect(status().isForbidden());
    }
}
