
package com.stackteck.ministry.auth;

import com.stackteck.ministry.auth.AuthDtos.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    private final int maxFailedAttempts;
    private final long lockoutMinutes;
    private final long refreshTokenDays;

    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            @Value("${app.security.max-failed-attempts:5}")
            int maxFailedAttempts,
            @Value("${app.security.lockout-minutes:15}")
            long lockoutMinutes,
            @Value("${app.jwt.refresh-token-days:7}")
            long refreshTokenDays
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenDays = refreshTokenDays;
        this.maxFailedAttempts = maxFailedAttempts;
        this.lockoutMinutes = lockoutMinutes;
    }

    @Transactional(noRollbackFor = {
            BadCredentialsException.class,
            ResponseStatusException.class
    })
    public AuthResponse login(LoginRequest request) {

        User user = userRepository
                .findByUsernameAndDeletedAtIsNull(request.username())
                .orElseThrow(() ->
                        new BadCredentialsException("Invalid username or password"));

        if (user.isLocked()) {
            throw new ResponseStatusException(
                    HttpStatus.LOCKED,
                    "Account temporarily locked. Try again later."
            );
        }

        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
        	user.recordFailedLogin(maxFailedAttempts, lockoutMinutes);

            throw new BadCredentialsException("Invalid username or password");
        }

        user.recordSuccessfulLogin();
        return issueTokens(user);
    }

    @Transactional(noRollbackFor = BadCredentialsException.class)
    public AuthResponse refresh(String rawToken) {

        String hash = hashToken(rawToken);

        RefreshToken stored = refreshTokenRepository
                .findByTokenHashAndRevokedAtIsNull(hash)
                .orElseThrow(() ->
                        new BadCredentialsException("Invalid refresh token"));

        if (!stored.getExpiresAt().isAfter(LocalDateTime.now())) {
            stored.revoke();
            throw new BadCredentialsException("Refresh token expired");
        }

        User user = stored.getUser();

        if (!user.isEnabled()) {
            stored.revoke();
            throw new BadCredentialsException("Account is unavailable");
        }

        stored.revoke();

        return issueTokens(user);
    }

    @Transactional
    public void logout(String rawToken) {

        RefreshToken stored = refreshTokenRepository
                .findByTokenHashAndRevokedAtIsNull(hashToken(rawToken))
                .orElseThrow(() ->
                        new BadCredentialsException("Invalid refresh token"));

        stored.revoke();
    }

    @Transactional
    public void changePassword(
            User user,
            ChangePasswordRequest request
    ) {
        User managedUser = getManagedUser(user);
        if (!passwordEncoder.matches(
                request.currentPassword(),
                managedUser.getPassword()
        )) {
            throw new BadCredentialsException("Current password is incorrect");
        }

        if (passwordEncoder.matches(
                request.newPassword(),
                managedUser.getPassword()
        )) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "New password must be different from the current password"
            );
        }

        managedUser.setPasswordHash(passwordEncoder.encode(request.newPassword()));

        refreshTokenRepository.revokeAllForUser(
                managedUser.getId(),
                LocalDateTime.now()
        );
    }

    @Transactional(readOnly = true)
    public UserSummary getCurrentUser(User user) {
        return toUserSummary(getManagedUser(user));
    }

    @Transactional
    public AuthResponse updateProfile(User user, UpdateProfileRequest request) {
        User managedUser = getManagedUser(user);
        String username = request.username().trim();
        String fullName = request.fullName().trim();

        if (!username.equals(managedUser.getUsername())
                && userRepository.existsByUsernameAndIdNot(username, managedUser.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Username is already in use"
            );
        }

        managedUser.updateProfile(username, fullName);
        try {
            userRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Username is already in use"
            );
        }

        refreshTokenRepository.revokeAllForUser(managedUser.getId(), LocalDateTime.now());
        return issueTokens(managedUser);
    }

    private User getManagedUser(User authenticatedUser) {
        return userRepository.findById(authenticatedUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "The authenticated account is no longer available"
                ));
    }

    private AuthResponse issueTokens(User user) {

        String accessToken = jwtService.generateAccessToken(user);
        String refreshToken = generateRefreshToken();

        RefreshToken stored = new RefreshToken(
                user,
                hashToken(refreshToken),
                LocalDateTime.now().plusDays(refreshTokenDays)
        );

        refreshTokenRepository.save(stored);

        return new AuthResponse(
                accessToken,
                refreshToken,
                "Bearer",
                jwtService.getAccessTokenExpirySeconds(),
                toUserSummary(user)
        );
    }

    private UserSummary toUserSummary(User user) {
        return new UserSummary(
                user.getId(),
                user.getUsername(),
                user.getFullName(),
                user.getRole(),
                user.getLastLogin()
        );
    }

    private String generateRefreshToken() {
        byte[] bytes = new byte[64];
        secureRandom.nextBytes(bytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(
                    token.getBytes(StandardCharsets.UTF_8)
            );

            return HexFormat.of().formatHex(hash);

        } catch (Exception ex) {
            throw new IllegalStateException("Unable to hash refresh token", ex);
        }
    }
}
