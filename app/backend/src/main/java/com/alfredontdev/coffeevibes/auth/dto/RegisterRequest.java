package com.alfredontdev.coffeevibes.auth.dto;

import com.alfredontdev.coffeevibes.users.entity.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** @NotNull and @Email/@Size never fire together, so each field yields a single message, as in Express. */
public record RegisterRequest(
        @NotNull(message = "Email inválido")
        @Email(regexp = User.EMAIL_REGEX, message = "Email inválido")
        String email,
        @NotEmpty(message = "Nombre requerido")
        String name,
        @NotNull(message = "Password debe tener al menos 6 caracteres")
        @Size(min = 6, message = "Password debe tener al menos 6 caracteres")
        String password) {}
