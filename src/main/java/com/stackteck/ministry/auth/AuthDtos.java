
package com.stackteck.ministry.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public final class AuthDtos {

    private AuthDtos() {}

    public record LoginRequest(
            @NotBlank
            @Size(max = 64)
            String username,

            @NotBlank
            @Size(max = 128)
            String password
    ) {}

    public record RefreshTokenRequest(
            @NotBlank
            String refreshToken
    ) {}

    public record ChangePasswordRequest(
            @NotBlank
            String currentPassword,

            @NotBlank
            @Size(min = 8, max = 128)
            String newPassword
    ) {}

    public record UpdateProfileRequest(
            @NotBlank
            @Size(min = 3, max = 64)
            @Pattern(regexp = "^[a-zA-Z0-9._-]+$")
            String username,

            @NotBlank
            @Size(max = 120)
            String fullName
    ) {}
    
    public record SetupKeyRequest(
            @NotBlank
            String setupKey
    ) {}

    public record InitialAccountSetupRequest(
            @NotBlank
            String setupKey,

            @NotBlank
            @Size(min = 3, max = 64)
            @Pattern(regexp = "^[a-zA-Z0-9._-]+$")
            String username,

            @NotBlank
            @Size(max = 120)
            String fullName,

            @NotBlank
            @Size(min = 8, max = 72)
            String password
    ) {}

    public record SetupStatusResponse(
            boolean signupAvailable,
            Role missingRole
    ) {}

    public record UserSummary(
            Long id,
            String username,
            String fullName,
            Role role,
            LocalDateTime lastLogin
    ) {}

    public record AuthResponse(
            String accessToken,
            String refreshToken,
            String tokenType,
            long expiresInSeconds,
            UserSummary user
    ) {}
}
