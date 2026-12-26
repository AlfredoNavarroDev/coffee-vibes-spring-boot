package com.alfredontdev.coffeevibes.orders.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;

public record CreateOrderRequest(
        @NotNull(message = "Tipo de entrega invalido")
        @Pattern(regexp = "DELIVERY|LOCAL", message = "Tipo de entrega invalido")
        String deliveryType,
        Integer addressId,
        String notes,
        @NotEmpty(message = "Debe incluir al menos un producto")
        List<@NotNull(message = "Producto invalido") @Valid Item> items) {

    public record Item(
            @NotNull(message = "Producto invalido") Integer productId,
            Integer productSizeId,
            @NotNull(message = "Cantidad debe ser mayor a 0")
            @Min(value = 1, message = "Cantidad debe ser mayor a 0")
            Integer quantity,
            List<@NotNull(message = "Modificador invalido") @Valid Modifier> modifiers) {}

    public record Modifier(@NotNull(message = "Modificador invalido") Integer modifierId) {}
}
