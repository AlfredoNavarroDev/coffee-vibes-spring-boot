package com.alfredontdev.coffeevibes.orders.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record UpdateOrderStatusRequest(
        @NotNull(message = "Estado invalido")
        @Pattern(regexp = "PENDING|PAID|PREPARING|READY|DELIVERED|CANCELLED", message = "Estado invalido")
        String status) {}
