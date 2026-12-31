package com.stackteck.ministry.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:auth-profile;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.jwt.secret=integration-test-jwt-secret-at-least-32-bytes",
        "app.initial-setup.key=integration-test-initial-setup-key-long-enough",
        "app.cors.allowed-origin=http://localhost:5173",
        "cloudinary.cloud-name=test-cloud",
        "cloudinary.api-key=test-api-key",
        "cloudinary.api-secret=test-api-secret"
})
class AuthApiIntegrationTest {

    private static final String ORIGINAL_PASSWORD = "Initial-password-123";
    private static final String CHANGED_PASSWORD = "Changed-password-123!";
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User recorder;

    @BeforeEach
    void setUp() {
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();
        recorder = userRepository.saveAndFlush(new User(
                "recorder.user",
                "Recorder Name",
                passwordEncoder.encode(ORIGINAL_PASSWORD),
                Role.RECORDER
        ));
    }

    @Test
    void profileUpdatePersistsAllowedFieldsAndRotatesTokens() throws Exception {
        Tokens login = login("recorder.user", ORIGINAL_PASSWORD);
        LocalDateTime lastLogin = userRepository.findById(recorder.getId())
                .orElseThrow()
                .getLastLogin();

        MvcResult updateResult = mockMvc.perform(put("/api/auth/me")
                        .header("Authorization", bearer(login))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "updated.recorder",
                                  "fullName": "Updated Recorder",
                                  "role": "VIEWER",
                                  "lastLogin": "2000-01-01T00:00:00",
                                  "passwordHash": "not-allowed"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("updated.recorder"))
                .andExpect(jsonPath("$.user.fullName").value("Updated Recorder"))
                .andExpect(jsonPath("$.user.role").value("RECORDER"))
                .andReturn();

        Tokens updated = objectMapper.readValue(
                updateResult.getResponse().getContentAsString(),
                Tokens.class
        );
        User persisted = userRepository.findById(recorder.getId()).orElseThrow();

        assertThat(persisted.getUsername()).isEqualTo("updated.recorder");
        assertThat(persisted.getFullName()).isEqualTo("Updated Recorder");
        assertThat(persisted.getRole()).isEqualTo(Role.RECORDER);
        assertThat(persisted.getLastLogin()).isEqualTo(lastLogin);

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", bearer(updated)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("updated.recorder"));

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                java.util.Map.of("refreshToken", login.refreshToken())
                        )))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void profileUpdateRejectsDuplicateUsernameAndInvalidInput() throws Exception {
        userRepository.saveAndFlush(new User(
                "already.taken",
                "Other Name",
                passwordEncoder.encode(ORIGINAL_PASSWORD),
                Role.VIEWER
        ));
        Tokens login = login("recorder.user", ORIGINAL_PASSWORD);

        mockMvc.perform(put("/api/auth/me")
                        .header("Authorization", bearer(login))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"already.taken","fullName":"Recorder Name"}
                                """))
                .andExpect(status().isConflict());

        mockMvc.perform(put("/api/auth/me")
                        .header("Authorization", bearer(login))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"invalid username","fullName":" "}
                                """))
                .andExpect(status().isBadRequest());

        assertThat(userRepository.findById(recorder.getId()).orElseThrow().getUsername())
                .isEqualTo("recorder.user");
    }

    @Test
    void profileUpdateRequiresAuthentication() throws Exception {
        mockMvc.perform(put("/api/auth/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"updated.recorder","fullName":"Updated Name"}
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredOrInvalidAccessTokenIsUnauthorizedSoClientCanRefresh() throws Exception {
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer invalid-or-expired-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void passwordChangeVerifiesCurrentPasswordAndRevokesRefreshTokens() throws Exception {
        Tokens login = login("recorder.user", ORIGINAL_PASSWORD);

        mockMvc.perform(post("/api/auth/change-password")
                        .header("Authorization", bearer(login))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "currentPassword", "wrong-current-password",
                                "newPassword", CHANGED_PASSWORD
                        ))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/change-password")
                        .header("Authorization", bearer(login))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "currentPassword", ORIGINAL_PASSWORD,
                                "newPassword", CHANGED_PASSWORD
                        ))))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                java.util.Map.of("refreshToken", login.refreshToken())
                        )))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "username", "recorder.user",
                                "password", ORIGINAL_PASSWORD
                        ))))
                .andExpect(status().isUnauthorized());

        login("recorder.user", CHANGED_PASSWORD);
    }

    @Test
    void passwordChangeEnforcesTheBackendLengthRange() throws Exception {
        Tokens login = login("recorder.user", ORIGINAL_PASSWORD);

        mockMvc.perform(post("/api/auth/change-password")
                        .header("Authorization", bearer(login))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "currentPassword", ORIGINAL_PASSWORD,
                                "newPassword", "short"
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/auth/change-password")
                        .header("Authorization", bearer(login))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "currentPassword", ORIGINAL_PASSWORD,
                                "newPassword", "x".repeat(129)
                        ))))
                .andExpect(status().isBadRequest());
    }

    private Tokens login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "username", username,
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(
                result.getResponse().getContentAsString(),
                Tokens.class
        );
    }

    private String bearer(Tokens response) {
        return "Bearer " + response.accessToken();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Tokens(String accessToken, String refreshToken) {}
}
