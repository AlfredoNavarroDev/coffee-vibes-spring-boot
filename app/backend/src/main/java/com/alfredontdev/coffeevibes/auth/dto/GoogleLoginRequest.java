package com.alfredontdev.coffeevibes.auth.dto;

import jakarta.validation.constraints.NotEmpty;

public record GoogleLoginRequest(@NotEmpty(message = "Credential de Google requerido") String credential) {}
