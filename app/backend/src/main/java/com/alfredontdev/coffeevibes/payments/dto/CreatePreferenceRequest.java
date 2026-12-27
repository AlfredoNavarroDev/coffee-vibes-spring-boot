package com.alfredontdev.coffeevibes.payments.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * BigDecimal so that a fractional id such as 1.5 fails validation with "ID de pedido requerido"; with an Integer,
 * "accept-float-as-int: false" would reject it while reading the body, without that message.
 */
public record CreatePreferenceRequest(
        @NotNull(message = "ID de pedido requerido")
        @Digits(integer = 9, fraction = 0, message = "ID de pedido requerido")
        BigDecimal orderId) {}
