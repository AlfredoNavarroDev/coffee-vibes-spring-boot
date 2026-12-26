package com.alfredontdev.coffeevibes.users.service;

import com.alfredontdev.coffeevibes.users.entity.Role;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Creates the first administrator, so no migration has to carry a password. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminInitializer implements ApplicationRunner {

    private static final int MIN_PASSWORD_LENGTH = 8;

    private final AdminProperties admin;
    private final UserRepository users;
    private final PasswordEncoder passwords;

    @Override
    public void run(ApplicationArguments args) {
        boolean hasEmail = StringUtils.hasText(admin.email());
        boolean hasPassword = StringUtils.hasText(admin.password());
        if (!hasEmail && !hasPassword) {
            return;
        }
        if (!hasEmail || !hasPassword || admin.password().length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException(
                    "ADMIN_EMAIL y ADMIN_PASSWORD (mínimo 8 caracteres) deben definirse juntos");
        }
        String email = admin.email().strip();
        if (!email.matches(User.EMAIL_REGEX)) {
            throw new IllegalStateException("ADMIN_EMAIL no es un email válido (el dominio debe llevar un punto)");
        }
        if (users.existsByRole(Role.ADMIN)) {
            return;
        }
        // Registration does not verify emails: whoever holds this account may not own the address.
        if (users.findByEmail(email).isPresent()) {
            log.warn("ADMIN_EMAIL already belongs to a customer account; no administrator was created");
            return;
        }
        User user = new User(email,
                StringUtils.hasText(admin.name()) ? admin.name() : "Admin",
                passwords.encode(admin.password()));
        user.setRole(Role.ADMIN);
        users.save(user);
        log.info("First administrator created");
    }
}
