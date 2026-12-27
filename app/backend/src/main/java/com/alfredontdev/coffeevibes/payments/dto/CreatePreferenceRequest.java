package com.alfredontdev.coffeevibes.payments.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** BigDecimal because Jackson truncates 1.5 to 1 for an Integer, which would pay another order. */
public record CreatePreferenceRequest(
        @NotNull(message = "ID de pedido requerido")
        @Digits(integer = 9, fraction = 0, message = "ID de pedido requerido")
        BigDecimal orderId) {}
