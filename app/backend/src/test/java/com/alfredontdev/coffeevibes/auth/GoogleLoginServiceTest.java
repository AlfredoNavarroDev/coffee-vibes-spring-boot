package com.alfredontdev.coffeevibes.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.auth.dto.AuthResponse;
import com.alfredontdev.coffeevibes.auth.dto.GoogleLoginRequest;
import com.alfredontdev.coffeevibes.auth.google.GoogleIdentity;
import com.alfredontdev.coffeevibes.auth.google.GoogleTokenVerifier;
import com.alfredontdev.coffeevibes.auth.service.AuthService;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class GoogleLoginServiceTest {

    @Mock UserRepository users;
    @Mock PasswordEncoder passwords;
    @Mock JwtService jwt;
    @Mock GoogleTokenVerifier google;
    @InjectMocks AuthService service;

    private static final GoogleLoginRequest REQUEST = new GoogleLoginRequest("cred");

    private void googleSays() {
        when(google.verify("cred")).thenReturn(new GoogleIdentity("g-1", "ana@x.com", "Ana"));
        when(jwt.generateToken(any(), any(), any())).thenReturn("tok");
    }

    private static User existing(String password, String googleId) {
        User u = new User("ana@x.com", "Ana", password);
        u.setId(3);
        u.setGoogleId(googleId);
        return u;
    }

    @Test
    void knownGoogleIdLogsInWithoutChanges() {
        googleSays();
        when(users.findByGoogleId("g-1")).thenReturn(Optional.of(existing("hashed", "g-1")));

        assertThat(service.googleLogin(REQUEST).user().id()).isEqualTo(3);
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void linkingAnExistingEmailRemovesItsPassword() {
        googleSays();
        User preRegistered = existing("attacker-hash", null);
        when(users.findByGoogleId("g-1")).thenReturn(Optional.empty());
        when(users.findByEmail("ana@x.com")).thenReturn(Optional.of(preRegistered));
        when(users.saveAndFlush(preRegistered)).thenReturn(preRegistered);

        service.googleLogin(REQUEST);

        assertThat(preRegistered.getGoogleId()).isEqualTo("g-1");
        assertThat(preRegistered.getPassword()).isNull();
    }

    @Test
    void newEmailCreatesAPasswordlessCustomer() {
        googleSays();
        when(users.findByGoogleId("g-1")).thenReturn(Optional.empty());
        when(users.findByEmail("ana@x.com")).thenReturn(Optional.empty());
        when(users.saveAndFlush(any(User.class))).thenAnswer(i -> {
            User saved = i.getArgument(0);
            assertThat(saved.getPassword()).isNull();
            assertThat(saved.getGoogleId()).isEqualTo("g-1");
            assertThat(saved.getName()).isEqualTo("Ana");
            saved.setId(8);
            return saved;
        });

        AuthResponse response = service.googleLogin(REQUEST);

        assertThat(response.user().id()).isEqualTo(8);
        assertThat(response.token()).isEqualTo("tok");
    }

    @Test
    void losingTheFirstLoginRaceReadsTheWinner() {
        googleSays();
        when(users.findByGoogleId("g-1"))
                .thenReturn(Optional.empty(), Optional.of(existing(null, "g-1")));
        when(users.findByEmail("ana@x.com")).thenReturn(Optional.empty());
        when(users.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("dup"));

        assertThat(service.googleLogin(REQUEST).user().id()).isEqualTo(3);
    }
}
