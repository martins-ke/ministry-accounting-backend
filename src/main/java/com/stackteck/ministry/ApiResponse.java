package com.stackteck.ministry;

import java.time.Instant;

/**
 * Standard API response envelope returned by all REST endpoints and error handlers.
 */
public record ApiResponse<T>(
        T body,
        String message,
        Instant time,
        boolean success
) {
    public static <T> ApiResponse<T> ok(T body, String message) {
        return new ApiResponse<>(body, message, Instant.now(), true);
    }

    public static <T> ApiResponse<T> ok(T body) {
        return ok(body, "Success");
    }

    public static <T> ApiResponse<T> fail(T body, String message) {
        return new ApiResponse<>(body, message, Instant.now(), false);
    }

    public static ApiResponse<Void> fail(String message) {
        return new ApiResponse<>(null, message, Instant.now(), false);
    }
}
