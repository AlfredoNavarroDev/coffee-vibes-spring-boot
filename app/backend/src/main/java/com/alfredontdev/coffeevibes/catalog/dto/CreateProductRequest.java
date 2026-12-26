package com.alfredontdev.coffeevibes.catalog.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** Only the fields the frontend sends. Sizes, modifiers and isActive are not writable through the API. */
public record CreateProductRequest(
        @NotBlank(message = "Nombre requerido") String name,
        String description,
        String imageUrl,
        @NotNull(message = "Categoría requerida") Integer categoryId,
        @NotBlank(message = "Tipo de producto requerido") String productType,
        Boolean hasSizes,
        @NotNull(message = "Precio base requerido")
        @DecimalMin(value = "0", message = "Precio base no puede ser negativo")
        @Digits(integer = 8, fraction = 2, message = "Precio base requerido") BigDecimal basePrice,
        @Min(value = 0, message = "Stock debe ser entero >= 0") Integer stock) {}
