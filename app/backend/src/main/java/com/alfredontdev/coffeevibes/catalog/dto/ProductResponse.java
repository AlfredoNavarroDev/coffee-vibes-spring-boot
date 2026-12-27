package com.alfredontdev.coffeevibes.catalog.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Same shape as the Express/Prisma JSON. Scalar nulls (description, imageUrl) stay `null`;
 * the relations are omitted when they were not loaded (PATCH stock, DELETE).
 */
public record ProductResponse(
        Integer id,
        String name,
        String description,
        String imageUrl,
        Integer categoryId,
        String productType,
        Boolean hasSizes,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal basePrice,
        Integer stock,
        Boolean isActive,
        Instant createdAt,
        Instant updatedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) CategorySummary category,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<SizeResponse> sizes,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<ModifierResponse> modifiers) {

    public ProductResponse withName(String newName) {
        return new ProductResponse(id, newName, description, imageUrl, categoryId, productType, hasSizes,
                basePrice, stock, isActive, createdAt, updatedAt, category, sizes, modifiers);
    }
}
