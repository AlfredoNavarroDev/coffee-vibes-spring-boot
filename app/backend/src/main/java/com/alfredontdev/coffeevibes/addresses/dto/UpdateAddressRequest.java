package com.alfredontdev.coffeevibes.addresses.dto;

import jakarta.validation.constraints.Pattern;

/** Partial update: a null field means "no change". */
public record UpdateAddressRequest(
        @Pattern(regexp = "(?s).*\\S.*", message = "Calle no puede estar vacia") String street,
        @Pattern(regexp = "(?s).*\\S.*", message = "Ciudad no puede estar vacia") String city,
        String reference,
        Boolean isDefault) {}
