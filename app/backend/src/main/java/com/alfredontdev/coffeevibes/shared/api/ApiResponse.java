package com.alfredontdev.coffeevibes.shared.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Success envelope shared by every module: {"success":true,"data"?,"message"?,"pagination"?}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(boolean success, T data, String message, Pagination pagination) {

    public record Pagination(int page, int limit, long total, int totalPages) {}

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null, null);
    }

    public static <T> ApiResponse<T> ok(T data, String message) {
        return new ApiResponse<>(true, data, message, null);
    }

    public static <T> ApiResponse<T> page(T data, Pagination pagination) {
        return new ApiResponse<>(true, data, null, pagination);
    }

    public static ApiResponse<Void> message(String message) {
        return new ApiResponse<>(true, null, message, null);
    }
}
