
package com.stackteck.ministry.auth;

import com.stackteck.ministry.auth.AuthDtos.*;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final InitialAccountSetupService initialAccountSetupService;

    public AuthController(
            AuthService authService,
            InitialAccountSetupService initialAccountSetupService
    ) {
        this.authService = authService;
        this.initialAccountSetupService = initialAccountSetupService;
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(
            @Valid @RequestBody LoginRequest request
    ) {
        return ResponseEntity.ok(authService.login(request));
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(
            @Valid @RequestBody RefreshTokenRequest request
    ) {
        return ResponseEntity.ok(
                authService.refresh(request.refreshToken())
        );
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @Valid @RequestBody RefreshTokenRequest request
    ) {
        authService.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/change-password")
    public ResponseEntity<Void> changePassword(
            @AuthenticationPrincipal User user,
            @Valid @RequestBody ChangePasswordRequest request
    ) {
        authService.changePassword(user, request);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public ResponseEntity<UserSummary> me(
            @AuthenticationPrincipal User user
    ) {
        return ResponseEntity.ok(authService.getCurrentUser(user));
    }

    @PutMapping("/me")
    public ResponseEntity<AuthResponse> updateProfile(
            @AuthenticationPrincipal User user,
            @Valid @RequestBody UpdateProfileRequest request
    ) {
        return ResponseEntity.ok(authService.updateProfile(user, request));
    }

    @GetMapping("/setup-status")
    public ResponseEntity<SetupStatusResponse> setupStatus() {
        return ResponseEntity.ok(
                initialAccountSetupService.getSetupStatus()
        );
    }

    @PostMapping("/verify-setup-key")
    public ResponseEntity<SetupStatusResponse> verifySetupKey(
            @Valid @RequestBody SetupKeyRequest request
    ) {
        return ResponseEntity.ok(
                initialAccountSetupService.verifySetupKey(
                        request.setupKey()
                )
        );
    }

    @PostMapping("/initial-setup")
    public ResponseEntity<Role> createInitialAccount(
            @Valid @RequestBody InitialAccountSetupRequest request
    ) {
        Role createdRole = initialAccountSetupService.createInitialAccount(
                request.setupKey(),
                request.username(),
                request.fullName(),
                request.password()
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(createdRole);
    }
}
