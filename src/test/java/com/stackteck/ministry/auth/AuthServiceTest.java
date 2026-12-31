package com.stackteck.ministry.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stackteck.ministry.auth.AuthDtos.AuthResponse;
import com.stackteck.ministry.auth.AuthDtos.ChangePasswordRequest;
import com.stackteck.ministry.auth.AuthDtos.UpdateProfileRequest;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

class AuthServiceTest {

    private UserRepository userRepository;
    private RefreshTokenRepository refreshTokenRepository;
    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private AuthService authService;
    private User user;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        refreshTokenRepository = mock(RefreshTokenRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        jwtService = mock(JwtService.class);
        authService = new AuthService(
                userRepository,
                refreshTokenRepository,
                passwordEncoder,
                jwtService,
                5,
                15,
                7
        );
        user = new User("old.user", "Original Name", "encoded-current-password", Role.RECORDER);

        when(userRepository.findById(null)).thenReturn(Optional.of(user));
        when(jwtService.generateAccessToken(user)).thenReturn("new-access-token");
        when(jwtService.getAccessTokenExpirySeconds()).thenReturn(900L);
    }

    @Test
    void updateProfilePersistsEditableFieldsAndRotatesTokens() {
        when(userRepository.existsByUsernameAndIdNot("new.user", null)).thenReturn(false);
        when(refreshTokenRepository.save(any(RefreshToken.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AuthResponse response = authService.updateProfile(
                user,
                new UpdateProfileRequest("new.user", "Updated Name")
        );

        assertThat(user.getUsername()).isEqualTo("new.user");
        assertThat(user.getFullName()).isEqualTo("Updated Name");
        assertThat(user.getRole()).isEqualTo(Role.RECORDER);
        assertThat(response.user().username()).isEqualTo("new.user");
        assertThat(response.user().fullName()).isEqualTo("Updated Name");
        assertThat(response.user().role()).isEqualTo(Role.RECORDER);
        assertThat(response.accessToken()).isEqualTo("new-access-token");
        assertThat(response.refreshToken()).isNotBlank();
        verify(userRepository).flush();
        verify(refreshTokenRepository).revokeAllForUser(isNull(), any(LocalDateTime.class));
    }

    @Test
    void updateProfileRejectsUsernameUsedByAnotherAccount() {
        when(userRepository.existsByUsernameAndIdNot("taken.name", null)).thenReturn(true);

        assertThatThrownBy(() -> authService.updateProfile(
                user,
                new UpdateProfileRequest("taken.name", "Updated Name")
        ))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(
                        ((ResponseStatusException) error).getStatusCode()
                ).isEqualTo(HttpStatus.CONFLICT));

        assertThat(user.getUsername()).isEqualTo("old.user");
        verify(userRepository, never()).flush();
        verify(refreshTokenRepository, never()).revokeAllForUser(any(), any());
    }

    @Test
    void changePasswordHashesNewPasswordAndRevokesRefreshTokens() {
        when(passwordEncoder.matches("current-password", "encoded-current-password"))
                .thenReturn(true);
        when(passwordEncoder.matches("new-password", "encoded-current-password"))
                .thenReturn(false);
        when(passwordEncoder.encode("new-password")).thenReturn("encoded-new-password");

        authService.changePassword(
                user,
                new ChangePasswordRequest("current-password", "new-password")
        );

        assertThat(user.getPassword()).isEqualTo("encoded-new-password");
        verify(refreshTokenRepository).revokeAllForUser(isNull(), any(LocalDateTime.class));
    }

    @Test
    void changePasswordRejectsIncorrectCurrentPassword() {
        when(passwordEncoder.matches("incorrect-password", "encoded-current-password"))
                .thenReturn(false);

        assertThatThrownBy(() -> authService.changePassword(
                user,
                new ChangePasswordRequest("incorrect-password", "new-password")
        )).isInstanceOf(BadCredentialsException.class);

        verify(passwordEncoder, never()).encode(any());
        verify(refreshTokenRepository, never()).revokeAllForUser(any(), any());
    }
}
