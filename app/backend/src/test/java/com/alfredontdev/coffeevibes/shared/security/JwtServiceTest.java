package com.alfredontdev.coffeevibes.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alfredontdev.coffeevibes.shared.config.AppProperties;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private static final String SECRET = "0123456789012345678901234567890123456789";
    private static final String SECRET_64 = SECRET + "0123456789012345678901234567890123456789".substring(0, 24);

    private JwtService service(String secret, Duration ttl) {
        return new JwtService(new AppProperties(new AppProperties.Jwt(secret, ttl), List.of()));
    }

    private static SecretKey key(String secret) {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    private static String headerOf(String token) {
        String first = token.split("\\.")[0];
        return new String(Base64.getUrlDecoder().decode(first), StandardCharsets.UTF_8);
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

    @Test
    void secretOf31BytesFailsFast() {
        assertThatThrownBy(() -> service(SECRET.substring(0, 31), Duration.ofHours(1)))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void secretOf32BytesIsAccepted() {
        assertThat(service(SECRET.substring(0, 32), Duration.ofHours(1))).isNotNull();
    }

    @Test
    void nullSecretFailsFast() {
        assertThatThrownBy(() -> service(null, Duration.ofHours(1)))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void longSecretStillSignsWithHs256() {
        String token = service(SECRET_64, Duration.ofHours(1)).generateToken(1, "a@b.com", "CUSTOMER");
        assertThat(headerOf(token)).contains("\"alg\":\"HS256\"");
    }

    @Test
    void hs512TokenWithSameSecretIsRejected() {
        String token = Jwts.builder()
                .claim("id", 1)
                .claim("email", "a@b.com")
                .claim("role", "CUSTOMER")
                .signWith(key(SECRET_64), Jwts.SIG.HS512)
                .compact();
        assertThatThrownBy(() -> service(SECRET_64, Duration.ofHours(1)).parse(token))
            .isInstanceOf(AppException.class)
            .hasMessage("Token inválido o expirado");
    }

    @Test
    void validlySignedTokenWithoutIdIsRejected() {
        String token = Jwts.builder()
                .claim("email", "a@b.com")
                .claim("role", "CUSTOMER")
                .signWith(key(SECRET), Jwts.SIG.HS256)
                .compact();
        assertThatThrownBy(() -> service(SECRET, Duration.ofHours(1)).parse(token))
            .isInstanceOf(AppException.class)
            .hasMessage("Token inválido o expirado");
    }

    @Test
    void validlySignedTokenWithoutRoleIsRejected() {
        String token = Jwts.builder()
                .claim("id", 1)
                .claim("email", "a@b.com")
                .signWith(key(SECRET), Jwts.SIG.HS256)
                .compact();
        assertThatThrownBy(() -> service(SECRET, Duration.ofHours(1)).parse(token))
            .isInstanceOf(AppException.class)
            .hasMessage("Token inválido o expirado");
    }

    @Test
    void validlySignedTokenWithUnknownRoleIsRejected() {
        String token = Jwts.builder()
                .claim("id", 1)
                .claim("email", "a@b.com")
                .claim("role", "HACKER")
                .signWith(key(SECRET), Jwts.SIG.HS256)
                .compact();
        assertThatThrownBy(() -> service(SECRET, Duration.ofHours(1)).parse(token))
            .isInstanceOf(AppException.class)
            .hasMessage("Token inválido o expirado");
    }
}
