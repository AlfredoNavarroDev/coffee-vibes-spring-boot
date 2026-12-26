package com.alfredontdev.coffeevibes.catalog.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;

public record ModifierResponse(
        Integer id,
        Integer productId,
        String name,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal extraPrice) {}
