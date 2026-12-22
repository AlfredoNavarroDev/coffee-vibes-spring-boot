package com.alfredontdev.coffeevibes.shared.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

public record ErrorResponse(boolean success, Body error) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Body(String code, String message, List<Detail> details) {}

    public record Detail(String field, String message) {}

    public static ErrorResponse of(String code, String message, List<Detail> details) {
        return new ErrorResponse(false, new Body(code, message, details));
    }
}
