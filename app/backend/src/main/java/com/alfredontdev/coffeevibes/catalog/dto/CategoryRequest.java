package com.alfredontdev.coffeevibes.catalog.dto;

import jakarta.validation.constraints.NotBlank;

public record CategoryRequest(@NotBlank(message = "Nombre requerido") String name) {}
