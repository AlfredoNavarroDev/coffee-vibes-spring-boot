package com.alfredontdev.coffeevibes.catalog.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record StockRequest(
        @NotNull(message = "Stock debe ser entero >= 0")
        @Min(value = 0, message = "Stock debe ser entero >= 0") Integer stock) {}
