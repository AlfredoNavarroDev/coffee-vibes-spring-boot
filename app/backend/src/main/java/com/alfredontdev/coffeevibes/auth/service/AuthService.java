package com.alfredontdev.coffeevibes.auth.service;

import com.alfredontdev.coffeevibes.auth.dto.AuthResponse;
import com.alfredontdev.coffeevibes.auth.dto.AuthUser;
import com.alfredontdev.coffeevibes.auth.dto.GoogleLoginRequest;
import com.alfredontdev.coffeevibes.auth.dto.LoginRequest;
import com.alfredontdev.coffeevibes.auth.dto.ProfileResponse;
import com.alfredontdev.coffeevibes.auth.dto.RegisterRequest;
import com.alfredontdev.coffeevibes.auth.google.GoogleIdentity;
import com.alfredontdev.coffeevibes.auth.google.GoogleTokenVerifier;
import com.alfredontdev.coffeevibes.shared.error.ConflictException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import com.alfredontdev.coffeevibes.shared.error.UnauthorizedException;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.time.ZoneOffset;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** No class-level transaction: each repository call commits on its own, so a lost race can be handled. */
@Service
public class AuthService {

    private static final String EMAIL_TAKEN = "El email ya está registrado";

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final JwtService jwt;
    private final GoogleTokenVerifier google;

    public AuthService(UserRepository users, PasswordEncoder passwords, JwtService jwt,
            GoogleTokenVerifier google) {
        this.users = users;
        this.passwords = passwords;
        this.jwt = jwt;
        this.google = google;
    }

    public AuthResponse register(RegisterRequest request) {
        if (users.findByEmail(request.email()).isPresent()) {
            throw new ConflictException(EMAIL_TAKEN);
        }
        User user = new User(request.email(), request.name(), passwords.encode(request.password()));
        try {
            return session(users.saveAndFlush(user));
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException(EMAIL_TAKEN); // lost the race against a concurrent register
        }
    }

    public AuthResponse login(LoginRequest request) {
        User user = users.findByEmail(request.email())
                .filter(u -> u.getPassword() != null && passwords.matches(request.password(), u.getPassword()))
                .orElseThrow(() -> new UnauthorizedException("Credenciales inválidas"));
        return session(user);
    }

    public AuthResponse googleLogin(GoogleLoginRequest request) {
        GoogleIdentity identity = google.verify(request.credential());
        try {
            return session(resolve(identity));
        } catch (DataIntegrityViolationException e) {
            return session(resolve(identity)); // a concurrent first login won: read what it wrote
        }
    }

    private User resolve(GoogleIdentity identity) {
        return users.findByGoogleId(identity.googleId())
                .orElseGet(() -> users.findByEmail(identity.email())
                        .map(existing -> link(existing, identity.googleId()))
                        .orElseGet(() -> create(identity)));
    }

    /**
     * Register does not verify emails, so whoever set this password may not own the address.
     * Google does prove ownership: drop the password so a pre-registered account cannot be kept.
     */
    private User link(User user, String googleId) {
        user.setGoogleId(googleId);
        user.setPassword(null);
        return users.saveAndFlush(user);
    }

    private User create(GoogleIdentity identity) {
        User user = new User(identity.email(), identity.name(), null);
        user.setGoogleId(identity.googleId());
        return users.saveAndFlush(user);
    }

    public ProfileResponse profile(Integer userId) {
        User u = users.findById(userId)
                .orElseThrow(() -> new NotFoundException("Usuario no encontrado"));
        return new ProfileResponse(u.getId(), u.getEmail(), u.getName(), u.getRole(), u.getPhone(),
                u.getGoogleId(), u.getCreatedAt().toInstant(ZoneOffset.UTC));
    }

    private AuthResponse session(User u) {
        String token = jwt.generateToken(u.getId(), u.getEmail(), u.getRole().name());
        return new AuthResponse(token, new AuthUser(u.getId(), u.getEmail(), u.getName(), u.getRole()));
    }
}
