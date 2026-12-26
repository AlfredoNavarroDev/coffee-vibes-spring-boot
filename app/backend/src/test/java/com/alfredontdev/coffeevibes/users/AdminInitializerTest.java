package com.alfredontdev.coffeevibes.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.users.entity.Role;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import com.alfredontdev.coffeevibes.users.service.AdminInitializer;
import com.alfredontdev.coffeevibes.users.service.AdminProperties;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AdminInitializerTest {

    @Mock UserRepository users;
    @Mock PasswordEncoder passwords;

    private void run(String email, String password, String name) {
        new AdminInitializer(new AdminProperties(email, password, name), users, passwords).run(null);
    }

    @Test
    void doesNothingWithoutCredentials() {
        run("", "", "");

        verifyNoInteractions(users, passwords);
    }

    @ParameterizedTest
    @CsvSource({"a@x.com,''", "'',secret123", "a@x.com,short"})
    void failsFastOnIncompleteOrWeakCredentials(String email, String password) {
        assertThatThrownBy(() -> run(email, password, ""))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(users);
    }

    @Test
    void createsTheAdminWithAnEncodedPassword() {
        when(users.findByEmail("a@x.com")).thenReturn(Optional.empty());
        when(passwords.encode("secret123")).thenReturn("hash");

        run("a@x.com", "secret123", "");

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getRole()).isEqualTo(Role.ADMIN);
        assertThat(saved.getValue().getPassword()).isEqualTo("hash");
        assertThat(saved.getValue().getName()).isEqualTo("Admin");
    }

    @Test
    void doesNothingWhenAnAdminAlreadyExists() {
        when(users.existsByRole(Role.ADMIN)).thenReturn(true);

        run("a@x.com", "secret123", "");

        verify(users, never()).save(any());
    }

    @Test
    void neverPromotesAnExistingAccount() {
        User customer = new User("a@x.com", "C", "h");
        when(users.findByEmail("a@x.com")).thenReturn(Optional.of(customer));

        run("a@x.com", "secret123", "");

        assertThat(customer.getRole()).isEqualTo(Role.CUSTOMER);
        verify(users, never()).save(any());
    }

    @Test
    void propertiesNeverExposeThePasswordWhenPrinted() {
        assertThat(new AdminProperties("a@x.com", "secret123", "A").toString())
                .doesNotContain("secret123");
    }
}
