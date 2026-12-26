package com.alfredontdev.coffeevibes.catalog.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;

/** Partial update: a null field means "no change". */
public record UpdateProductRequest(
        @Pattern(regexp = ".*\\S.*", message = "Nombre no puede estar vacío") String name,
        String description,
        String imageUrl,
        Integer categoryId,
        String productType,
        Boolean hasSizes,
        @DecimalMin(value = "0", message = "Precio base no puede ser negativo")
        @Digits(integer = 8, fraction = 2, message = "Precio debe ser decimal") BigDecimal basePrice,
        @Min(value = 0, message = "Stock debe ser entero >= 0") Integer stock) {}
