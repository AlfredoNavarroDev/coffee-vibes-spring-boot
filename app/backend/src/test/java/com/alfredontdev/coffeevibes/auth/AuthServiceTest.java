package com.alfredontdev.coffeevibes.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.auth.dto.AuthResponse;
import com.alfredontdev.coffeevibes.auth.dto.LoginRequest;
import com.alfredontdev.coffeevibes.auth.dto.RegisterRequest;
import com.alfredontdev.coffeevibes.auth.service.AuthService;
import com.alfredontdev.coffeevibes.shared.error.ConflictException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import com.alfredontdev.coffeevibes.shared.error.UnauthorizedException;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.users.entity.Role;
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
class AuthServiceTest {

    @Mock UserRepository users;
    @Mock PasswordEncoder passwords;
    @Mock JwtService jwt;
    @InjectMocks AuthService service;

    private static User user(int id, String email, String password) {
        User u = new User(email, "Ana", password);
        u.setId(id);
        return u;
    }

    @Test
    void registerStoresTheHashAndReturnsATokenForACustomer() {
        when(users.findByEmail("a@x.com")).thenReturn(Optional.empty());
        when(passwords.encode("secret1")).thenReturn("hashed");
        when(users.saveAndFlush(any(User.class))).thenAnswer(i -> {
            User saved = i.getArgument(0);
            assertThat(saved.getPassword()).isEqualTo("hashed");
            saved.setId(7);
            return saved;
        });
        when(jwt.generateToken(7, "a@x.com", "CUSTOMER")).thenReturn("tok");

        AuthResponse response = service.register(new RegisterRequest("a@x.com", "Ana", "secret1"));

        assertThat(response.token()).isEqualTo("tok");
        assertThat(response.user().id()).isEqualTo(7);
        assertThat(response.user().role()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    void registerWithUsedEmailIsAConflict() {
        when(users.findByEmail("a@x.com")).thenReturn(Optional.of(user(1, "a@x.com", "h")));

        assertThatThrownBy(() -> service.register(new RegisterRequest("a@x.com", "Ana", "secret1")))
                .isInstanceOf(ConflictException.class)
                .hasMessage("El email ya está registrado");
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void registerLosingTheEmailRaceIsAConflict() {
        when(users.findByEmail("a@x.com")).thenReturn(Optional.empty());
        when(passwords.encode("secret1")).thenReturn("hashed");
        when(users.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("dup"));

        assertThatThrownBy(() -> service.register(new RegisterRequest("a@x.com", "Ana", "secret1")))
                .isInstanceOf(ConflictException.class)
                .hasMessage("El email ya está registrado");
    }

    @Test
    void loginReturnsATokenWhenThePasswordMatches() {
        when(users.findByEmail("a@x.com")).thenReturn(Optional.of(user(1, "a@x.com", "hashed")));
        when(passwords.matches("secret1", "hashed")).thenReturn(true);
        when(jwt.generateToken(1, "a@x.com", "CUSTOMER")).thenReturn("tok");

        assertThat(service.login(new LoginRequest("a@x.com", "secret1")).token()).isEqualTo("tok");
    }

    @Test
    void loginRejectsUnknownEmailGoogleOnlyAccountAndWrongPasswordAlike() {
        when(users.findByEmail("nobody@x.com")).thenReturn(Optional.empty());
        when(users.findByEmail("google@x.com")).thenReturn(Optional.of(user(1, "google@x.com", null)));
        when(users.findByEmail("a@x.com")).thenReturn(Optional.of(user(2, "a@x.com", "hashed")));
        when(passwords.matches(anyString(), anyString())).thenReturn(false);

        for (String email : new String[] {"nobody@x.com", "google@x.com", "a@x.com"}) {
            assertThatThrownBy(() -> service.login(new LoginRequest(email, "nope")))
                    .isInstanceOf(UnauthorizedException.class)
                    .hasMessage("Credenciales inválidas");
        }
    }

    @Test
    void profileOfADeletedUserIsNotFound() {
        when(users.findById(9)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.profile(9))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Usuario no encontrado");
    }
}
