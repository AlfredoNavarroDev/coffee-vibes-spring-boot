package com.alfredontdev.coffeevibes.catalog.dto;

import com.alfredontdev.coffeevibes.catalog.entity.Size;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;

public record SizeResponse(
        Integer id,
        Integer productId,
        Size size,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal price) {}
