package com.alfredontdev.coffeevibes.auth.dto;

import com.alfredontdev.coffeevibes.users.entity.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public record LoginRequest(
        @NotNull(message = "Email inválido")
        @Email(regexp = User.EMAIL_REGEX, message = "Email inválido")
        String email,
        @NotEmpty(message = "Password requerido")
        String password) {}
