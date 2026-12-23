package com.alfredontdev.coffeevibes.catalog.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** `products` is present only in the list endpoint (active product ids), like Express. */
public record CategoryResponse(
        Integer id,
        String name,
        String slug,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<ProductIdResponse> products) {}
