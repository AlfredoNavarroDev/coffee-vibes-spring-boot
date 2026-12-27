package com.alfredontdev.coffeevibes.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Every test uses its own client address, so tests do not share buckets. */
@SpringBootTest(properties = {"app.rate-limit.login=2", "app.rate-limit.register=1", "app.rate-limit.google=1"})
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class AuthRateLimitE2ETest {

    private static final String WRONG_LOGIN = "{\"email\":\"nobody@x.com\",\"password\":\"wrong-password\"}";

    @Autowired MockMvc mvc;

    private ResultActions send(MockHttpServletRequestBuilder request, String address, String body) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body).with(r -> {
            r.setRemoteAddr(address);
            return r;
        }));
    }

    private ResultActions login(String address) throws Exception {
        return send(post("/auth/login"), address, WRONG_LOGIN);
    }

    private void exhaustLogin(String address) throws Exception {
        login(address).andExpect(status().isUnauthorized());
        login(address).andExpect(status().isUnauthorized());
    }

    @Test
    void thirdLoginIs429AndOtherAddressesAreNotAffected() throws Exception {
        exhaustLogin("10.0.0.1");
        login("10.0.0.1")
            .andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error.code").value("TOO_MANY_REQUESTS"))
            .andExpect(jsonPath("$.error.message").value("Demasiados intentos, espera un momento"));
        login("10.0.0.2").andExpect(status().isUnauthorized());
    }

    @Test
    void registerHasItsOwnBucket() throws Exception {
        send(post("/auth/register"), "10.0.0.3", "{}").andExpect(status().isBadRequest());
        send(post("/auth/register"), "10.0.0.3", "{}").andExpect(status().isTooManyRequests());
        login("10.0.0.3").andExpect(status().isUnauthorized());
    }

    @Test
    void secondGoogleLoginIs429() throws Exception {
        send(post("/auth/google"), "10.0.0.4", "{}").andExpect(status().isBadRequest());
        send(post("/auth/google"), "10.0.0.4", "{}").andExpect(status().isTooManyRequests());
    }

    @Test
    void catalogIsNeverLimited() throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(get("/products")).andExpect(status().isOk());
        }
    }

    @Test
    void limitedResponseKeepsCorsHeaders() throws Exception {
        exhaustLogin("10.0.0.5");
        send(post("/auth/login").header("Origin", "http://localhost:3000"), "10.0.0.5", WRONG_LOGIN)
            .andExpect(status().isTooManyRequests())
            .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));
    }

    // Spring routes on the decoded path, so these spellings reach the login controller too.
    @ParameterizedTest
    @ValueSource(strings = {"/auth/log%69n", "/%61uth/login", "/auth/%6C%6F%67%69%6E"})
    void percentEncodedPathSharesTheBucket(String path) throws Exception {
        String address = "10.0.1." + Math.abs(path.hashCode() % 250);
        exhaustLogin(address);
        send(post(URI.create(path)), address, WRONG_LOGIN).andExpect(status().isTooManyRequests());
    }

    // Path parameters and extra slashes never get as far as checking a password.
    @ParameterizedTest
    @ValueSource(strings = {"/auth/login;x=1", "/auth;x=1/login", "//auth/login", "/auth//login", "/auth/login/"})
    void otherSpellingsDoNotReachLogin(String path) throws Exception {
        var response = send(post(URI.create("http://localhost" + path)), "10.0.0.6", WRONG_LOGIN)
            .andReturn().getResponse();
        // 400: rejected by Spring Security's firewall; 401/404: nothing behind the security chain.
        assertThat(response.getStatus()).isIn(400, 401, 404);
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("Credenciales");
    }
}
