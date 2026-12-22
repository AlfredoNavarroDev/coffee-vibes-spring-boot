package com.alfredontdev.coffeevibes.shared.error;

import java.util.List;
import org.springframework.http.HttpStatus;

public class AppException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final List<ErrorResponse.Detail> details;

    public AppException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    public AppException(HttpStatus status, String code, String message, List<ErrorResponse.Detail> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
    public List<ErrorResponse.Detail> details() { return details; }
}
