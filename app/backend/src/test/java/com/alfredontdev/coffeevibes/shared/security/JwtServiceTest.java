package com.alfredontdev.coffeevibes.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alfredontdev.coffeevibes.shared.config.AppProperties;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private static final String SECRET = "0123456789012345678901234567890123456789";

    private JwtService service(String secret, Duration ttl) {
        return new JwtService(new AppProperties(new AppProperties.Jwt(secret, ttl), List.of()));
    }

    @Test
    void roundTripPreservesClaims() {
        JwtService s = service(SECRET, Duration.ofHours(1));
        String token = s.generateToken(7, "a@b.com", "ADMIN");
        AuthenticatedUser u = s.parse(token);
        assertThat(u).isEqualTo(new AuthenticatedUser(7, "a@b.com", "ADMIN"));
    }

    @Test
    void expiredTokenIsRejected() {
        JwtService s = service(SECRET, Duration.ofSeconds(-1));
        String token = s.generateToken(1, "a@b.com", "CUSTOMER");
        assertThatThrownBy(() -> s.parse(token))
            .isInstanceOf(AppException.class)
            .hasMessage("Token inválido o expirado");
    }

    @Test
    void tokenSignedWithOtherSecretIsRejected() {
        String token = service("ZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZ", Duration.ofHours(1))
                .generateToken(1, "a@b.com", "CUSTOMER");
        assertThatThrownBy(() -> service(SECRET, Duration.ofHours(1)).parse(token))
            .isInstanceOf(AppException.class);
    }

    @Test
    void garbageTokenIsRejected() {
        assertThatThrownBy(() -> service(SECRET, Duration.ofHours(1)).parse("no.es.jwt"))
            .isInstanceOf(AppException.class);
    }

    @Test
    void shortSecretFailsFast() {
        assertThatThrownBy(() -> service("corto", Duration.ofHours(1)))
            .isInstanceOf(IllegalStateException.class);
    }
}
