
package com.stackteck.ministry.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.stackteck.ministry.auth.AuthDtos.SetupStatusResponse;

import java.nio.charset.StandardCharsets;

@Service
public class InitialAccountSetupService {

    private final UserRepository userRepository;
    private final AccountSetupStateRepository setupStateRepository;
    private final PasswordEncoder passwordEncoder;
    private final String initialSetupKey;

    public InitialAccountSetupService(
            UserRepository userRepository,
            AccountSetupStateRepository setupStateRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.initial-setup.key:}") String initialSetupKey
    ) {
        this.userRepository = userRepository;
        this.setupStateRepository = setupStateRepository;
        this.passwordEncoder = passwordEncoder;
        this.initialSetupKey = initialSetupKey;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void initializeSetupState() {

        if (setupStateRepository.existsById(1L)) {
            return;
        }

        boolean recorderExists = userRepository
                .existsByRoleAndDeletedAtIsNull(Role.RECORDER);

        boolean viewerExists = userRepository
                .existsByRoleAndDeletedAtIsNull(Role.VIEWER);

        String keyHash;

        if (recorderExists && viewerExists) {
            keyHash = "INVALIDATED";
        } else {
            validateConfiguredKey();
            keyHash = passwordEncoder.encode(initialSetupKey);
        }

        AccountSetupState state = new AccountSetupState(keyHash);

        if (recorderExists && viewerExists) {
            state.completeSetup();
        }

        setupStateRepository.saveAndFlush(state);
    }

    @Transactional(readOnly = true)
    public SetupStatusResponse getSetupStatus() {

        boolean recorderExists = userRepository
                .existsByRoleAndDeletedAtIsNull(Role.RECORDER);

        boolean viewerExists = userRepository
                .existsByRoleAndDeletedAtIsNull(Role.VIEWER);

        if (recorderExists && viewerExists) {
            return new SetupStatusResponse(false, null);
        }

        Role missingRole = !recorderExists
                ? Role.RECORDER
                : Role.VIEWER;

        return new SetupStatusResponse(true, missingRole);
    }

    @Transactional(readOnly = true)
    public SetupStatusResponse verifySetupKey(String setupKey) {

        AccountSetupState state = setupStateRepository
                .findById(1L)
                .orElseThrow(() -> new IllegalStateException(
                        "Account setup state has not been initialized"
                ));

        if (state.isSetupCompleted()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Initial account setup is already complete"
            );
        }

        SetupStatusResponse status = getSetupStatus();

        if (!status.signupAvailable()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Both initial accounts already exist"
            );
        }

        if (!isValidSetupKeyFormat(setupKey)
                || !passwordEncoder.matches(
                        setupKey,
                        state.getSetupKeyHash()
                )) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Invalid setup key"
            );
        }

        return status;
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public Role createInitialAccount(
            String setupKey,
            String username,
            String fullName,
            String password
    ) {

        AccountSetupState state = setupStateRepository
                .findByIdForUpdate(1L)
                .orElseThrow(() -> new IllegalStateException(
                        "Account setup state has not been initialized"
                ));

        if (state.isSetupCompleted()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Initial account setup is already complete"
            );
        }

        if (!isValidSetupKeyFormat(setupKey)
                || !passwordEncoder.matches(
                        setupKey,
                        state.getSetupKeyHash()
                )) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Invalid setup key"
            );
        }

        boolean recorderExists = userRepository
                .existsByRoleAndDeletedAtIsNull(Role.RECORDER);

        boolean viewerExists = userRepository
                .existsByRoleAndDeletedAtIsNull(Role.VIEWER);

        if (recorderExists && viewerExists) {
            state.completeSetup();

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Both initial accounts already exist"
            );
        }

        Role missingRole = !recorderExists
                ? Role.RECORDER
                : Role.VIEWER;

        if (userRepository.existsByUsername(username)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Username is already taken"
            );
        }

        User user = new User(
                username,
                fullName,
                passwordEncoder.encode(password),
                missingRole
        );

        userRepository.saveAndFlush(user);

        boolean bothAccountsExist =
                userRepository.existsByRoleAndDeletedAtIsNull(Role.RECORDER)
                && userRepository.existsByRoleAndDeletedAtIsNull(Role.VIEWER);

        if (bothAccountsExist) {
            state.completeSetup();
        }

        return missingRole;
    }

    private boolean isValidSetupKeyFormat(String setupKey) {

        if (setupKey == null || setupKey.isBlank()) {
            return false;
        }

        int length = setupKey.getBytes(StandardCharsets.UTF_8).length;

        return length >= 32 && length <= 72;
    }

    private void validateConfiguredKey() {

        if (!isValidSetupKeyFormat(initialSetupKey)) {
            throw new IllegalStateException(
                    "INITIAL_SETUP_KEY must contain between 32 and 72 UTF-8 bytes"
            );
        }
    }
}
