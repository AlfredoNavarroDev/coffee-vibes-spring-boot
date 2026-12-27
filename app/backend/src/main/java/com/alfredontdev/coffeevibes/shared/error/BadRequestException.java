package com.alfredontdev.coffeevibes.shared.error;

import java.util.List;
import org.springframework.http.HttpStatus;

/** A rule only the service can check, reported with the same shape as bean validation. */
public class BadRequestException extends AppException {
    public BadRequestException(String field, String message) {
        super(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Datos inválidos",
                List.of(new ErrorResponse.Detail(field, message)));
    }

    /** For rules whose message the frontend shows as is: no field details. */
    public BadRequestException(String message) {
        super(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message);
    }
}
