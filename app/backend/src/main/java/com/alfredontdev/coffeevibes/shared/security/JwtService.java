package com.alfredontdev.coffeevibes.shared.security;

import com.alfredontdev.coffeevibes.shared.config.AppProperties;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;
import java.util.Set;
import javax.crypto.SecretKey;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private static final Set<String> ROLES = Set.of("CUSTOMER", "ADMIN");

    private final SecretKey key;
    private final Duration expiresIn;

    public JwtService(AppProperties props) {
        byte[] bytes = props.jwt().secret() == null
                ? new byte[0] : props.jwt().secret().getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET debe tener al menos 32 bytes");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.expiresIn = props.jwt().expiresIn();
    }

    public String generateToken(Integer id, String email, String role) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .claim("id", id)
                .claim("email", email)
                .claim("role", role)
                .issuedAt(new Date(now))
                .expiration(new Date(now + expiresIn.toMillis()))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    public AuthenticatedUser parse(String token) {
        try {
            Jws<Claims> jws = Jwts.parser().verifyWith(key).build().parseSignedClaims(token);
            if (!"HS256".equals(jws.getHeader().getAlgorithm())) {
                throw invalid();
            }
            Claims c = jws.getPayload();
            Integer id = c.get("id", Integer.class);
            String email = c.get("email", String.class);
            String role = c.get("role", String.class);
            if (id == null || email == null || role == null || !ROLES.contains(role)) {
                throw invalid();
            }
            return new AuthenticatedUser(id, email, role);
        } catch (JwtException | IllegalArgumentException e) {
            throw invalid();
        }
    }

    private static AppException invalid() {
        return new AppException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Token inválido o expirado");
    }
}
