package com.alfredontdev.coffeevibes.addresses.dto;

import jakarta.validation.constraints.NotBlank;

public record CreateAddressRequest(
        @NotBlank(message = "Calle requerida") String street,
        @NotBlank(message = "Ciudad requerida") String city,
        String reference,
        Boolean isDefault) {}
