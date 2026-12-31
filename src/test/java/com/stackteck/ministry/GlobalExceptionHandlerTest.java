package com.stackteck.ministry;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void badRequestReturnsFailureApiResponse() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleBadRequest(new IllegalArgumentException("Invalid amount"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(Objects.requireNonNull(response.getBody()).success()).isFalse();
        assertThat(response.getBody().message()).isEqualTo("Invalid amount");
        assertThat(response.getBody().time()).isNotNull();
    }

    @Test
    void accessDeniedReturnsForbidden() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleAccessDenied(new AccessDeniedException("Denied"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(Objects.requireNonNull(response.getBody()).success()).isFalse();
    }

    @Test
    void unexpectedExceptionHidesInternalDetails() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleUnexpected(new RuntimeException("DB password leak"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(Objects.requireNonNull(response.getBody()).success()).isFalse();
        assertThat(response.getBody().message()).doesNotContain("DB password leak");
    }

    @Test
    void responseStatusExceptionPreservesStatusAndReason() {
        ResponseEntity<ApiResponse<Void>> response =
            handler.handleResponseStatus(new ResponseStatusException(HttpStatus.LOCKED, "Account locked"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.LOCKED);
        assertThat(Objects.requireNonNull(response.getBody()).message()).isEqualTo("Account locked");
    }
}
