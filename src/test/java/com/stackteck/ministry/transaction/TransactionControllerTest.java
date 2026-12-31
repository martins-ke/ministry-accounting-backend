package com.stackteck.ministry.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.stackteck.ministry.audit.AuditLog;
import com.stackteck.ministry.audit.AuditLogRepository;
import com.stackteck.ministry.attachment.FileStorageService;
import com.stackteck.ministry.attachment.StorageProvider;
import com.stackteck.ministry.auth.RefreshTokenRepository;
import com.stackteck.ministry.auth.Role;
import com.stackteck.ministry.auth.User;
import com.stackteck.ministry.auth.UserRepository;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.LocalDateTime;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.mock.web.MockMultipartFile;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:transaction-api;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.jwt.secret=transaction-integration-jwt-secret-at-least-32-bytes",
        "app.initial-setup.key=transaction-integration-setup-key-long-enough",
        "app.cors.allowed-origin=http://localhost:5173",
        "cloudinary.cloud-name=test-cloud",
        "cloudinary.api-key=test-api-key",
        "cloudinary.api-secret=test-api-secret"
})
class TransactionControllerTest {

    private static final String PASSWORD = "Recorder-password-123";
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private FileStorageService fileStorageService;

    private User recorder;
    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS attachments (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    transaction_id BIGINT,
                    storage_key VARCHAR(128) NOT NULL,
                    original_filename VARCHAR(255) NOT NULL,
                    mime_type VARCHAR(100) NOT NULL,
                    file_size_bytes BIGINT NOT NULL,
                    caption VARCHAR(300) NOT NULL,
                    status VARCHAR(20) NOT NULL,
                    storage_provider VARCHAR(32) NOT NULL DEFAULT 'CLOUDINARY',
                    uploaded_by BIGINT NOT NULL,
                    uploaded_at TIMESTAMP NOT NULL,
                    deleted_at TIMESTAMP NULL
                )
                """);
        jdbcTemplate.update("DELETE FROM attachments");
        auditLogRepository.deleteAll();
        transactionRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();

        recorder = userRepository.saveAndFlush(new User(
                "recorder.test",
                "Test Recorder",
                passwordEncoder.encode(PASSWORD),
                Role.RECORDER
        ));
        userRepository.saveAndFlush(new User(
                "viewer.test",
                "Test Viewer",
                passwordEncoder.encode(PASSWORD),
                Role.VIEWER
        ));
    }

    @Test
    void recorderCreatesIncomeAndExpenditureWithChronologicalBalances() throws Exception {
        Tokens tokens = login("recorder.test");
        create(tokens, transaction("2026-01-02", "Offering", "INCOME", "10000.00", "Tithes", null));
        create(tokens, transaction("2026-01-05", "School supplies", "EXPENDITURE", "2000.00", "Education", null));
        create(tokens, transaction("2026-01-10", "Donation", "INCOME", "5000.00", "Tithes", "MPESA-1"));
        create(tokens, transaction("2026-01-15", "Transport", "EXPENDITURE", "1500.00", "Travel", null));

        mockMvc.perform(get("/api/transactions?page=0&size=2")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.body.totalElements").value(4))
                .andExpect(jsonPath("$.body.totalPages").value(2))
                .andExpect(jsonPath("$.body.items[0].description").value("Transport"))
                .andExpect(jsonPath("$.body.items[0].runningBalance").value(11500.0))
                .andExpect(jsonPath("$.body.items[1].description").value("Donation"))
                .andExpect(jsonPath("$.body.items[1].runningBalance").value(13000.0))
                .andExpect(jsonPath("$.body.openingBalance").value(0.0))
                .andExpect(jsonPath("$.body.periodIncome").value(15000.0))
                .andExpect(jsonPath("$.body.periodExpenditure").value(3500.0))
                .andExpect(jsonPath("$.body.closingBalance").value(11500.0));

        mockMvc.perform(get("/api/transactions?page=1&size=2")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.items[0].runningBalance").value(8000.0))
                .andExpect(jsonPath("$.body.items[1].runningBalance").value(10000.0));

        mockMvc.perform(get("/api/transactions?type=EXPENDITURE&q=school&page=0&size=10")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalElements").value(1))
                .andExpect(jsonPath("$.body.items[0].runningBalance").value(8000.0));

        mockMvc.perform(get("/api/transactions?from=2026-02-01&to=2026-02-28")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.openingBalance").value(11500.0))
                .andExpect(jsonPath("$.body.periodIncome").value(0.0))
                .andExpect(jsonPath("$.body.closingBalance").value(11500.0));
    }

    @Test
    void selectedMonthLimitsRowsAndCalculatesMonthlyTotals() throws Exception {
        Tokens tokens = login("recorder.test");
        create(tokens, transaction(
                "2025-12-30", "Previous month offering", "INCOME", "1200.00", null, null
        ));
        create(tokens, transaction(
                "2026-01-03", "Monthly offering", "INCOME", "7000.00", null, null
        ));
        create(tokens, transaction(
                "2026-01-15", "Monthly supplies", "EXPENDITURE", "1500.00", null, null
        ));
        create(tokens, transaction(
                "2026-02-04", "Next month donation", "INCOME", "900.00", null, null
        ));

        mockMvc.perform(get("/api/transactions")
                        .param("month", "2026-01")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalElements").value(2))
                .andExpect(jsonPath("$.body.items[0].description").value("Monthly supplies"))
                .andExpect(jsonPath("$.body.items[1].description").value("Monthly offering"))
                .andExpect(jsonPath("$.body.openingBalance").value(1200.0))
                .andExpect(jsonPath("$.body.periodIncome").value(7000.0))
                .andExpect(jsonPath("$.body.periodExpenditure").value(1500.0))
                .andExpect(jsonPath("$.body.closingBalance").value(6700.0));
    }

    @Test
    void dashboardSummaryIsAuthenticatedAndReturnsZeroForAnEmptyLedger() throws Exception {
        mockMvc.perform(get("/api/dashboard/summary"))
                .andExpect(status().isUnauthorized());

        Tokens recorderTokens = login("recorder.test");
        Tokens viewerTokens = login("viewer.test");

        for (Tokens tokens : List.of(recorderTokens, viewerTokens)) {
            mockMvc.perform(get("/api/dashboard/summary")
                            .header("Authorization", bearer(tokens)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.body.totalIncome").value(0.0))
                    .andExpect(jsonPath("$.body.totalExpenditure").value(0.0))
                    .andExpect(jsonPath("$.body.currentBalance").value(0.0));
        }
    }

    @Test
    void dashboardSummaryMatchesLedgerAndExcludesSoftDeletedTransactions() throws Exception {
        Tokens recorderTokens = login("recorder.test");
        create(recorderTokens, transaction(
                "2026-01-02", "Offering", "INCOME", "1000.20", null, null
        ));
        long deletedIncomeId = create(recorderTokens, transaction(
                "2026-01-05", "Reversed donation", "INCOME", "2.45", null, null
        ));
        create(recorderTokens, transaction(
                "2026-01-08", "Supplies", "EXPENDITURE", "125.05", null, null
        ));
        mockMvc.perform(delete("/api/transactions/{id}", deletedIncomeId)
                        .header("Authorization", bearer(recorderTokens)))
                .andExpect(status().isNoContent());

        MvcResult dashboardResult = mockMvc.perform(get("/api/dashboard/summary")
                        .header("Authorization", bearer(recorderTokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalIncome").value(1000.20))
                .andExpect(jsonPath("$.body.totalExpenditure").value(125.05))
                .andExpect(jsonPath("$.body.currentBalance").value(875.15))
                .andReturn();

        String dashboardJson = dashboardResult.getResponse().getContentAsString();
        assertThat(dashboardJson)
                .contains(
                        "\"totalIncome\":1000.20",
                        "\"totalExpenditure\":125.05",
                        "\"currentBalance\":875.15"
                );
        JsonNode dashboardBody = objectMapper.readTree(dashboardJson).path("body");

        MvcResult ledgerResult = mockMvc.perform(get("/api/transactions")
                        .header("Authorization", bearer(recorderTokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.closingBalance").value(875.15))
                .andReturn();
        assertThat(objectMapper.readTree(ledgerResult.getResponse().getContentAsString())
                .path("body").path("closingBalance").asDouble())
                .isEqualTo(dashboardBody.path("currentBalance").asDouble());

        Tokens viewerTokens = login("viewer.test");
        mockMvc.perform(get("/api/dashboard/summary")
                        .header("Authorization", bearer(viewerTokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.currentBalance").value(875.15));
    }

    @Test
    void recorderCanEditAndSoftDeleteAndBalancesRecalculate() throws Exception {
        Tokens tokens = login("recorder.test");
        long firstId = create(tokens, transaction(
                "2026-01-02", "Offering", "INCOME", "10000.00", null, null
        ));
        create(tokens, transaction(
                "2026-01-05", "Supplies", "EXPENDITURE", "2000.00", null, null
        ));
        create(tokens, transaction(
                "2026-01-10", "Donation", "INCOME", "5000.00", null, null
        ));

        mockMvc.perform(put("/api/transactions/{id}", firstId)
                        .header("Authorization", bearer(tokens))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(transaction(
                                "2026-01-02", "Updated offering", "INCOME", "12000.00", null, null
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.description").value("Updated offering"))
                .andExpect(jsonPath("$.body.runningBalance").value(12000.0));

        mockMvc.perform(get("/api/transactions?type=EXPENDITURE")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.items[0].runningBalance").value(10000.0));

        mockMvc.perform(delete("/api/transactions/{id}", firstId)
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/transactions/{id}", firstId)
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/transactions")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalElements").value(2))
                .andExpect(jsonPath("$.body.items[0].runningBalance").value(3000.0))
                .andExpect(jsonPath("$.body.items[1].runningBalance").value(-2000.0));

        List<AuditLog> auditEntries =
                auditLogRepository.findByEntityAndEntityIdOrderByCreatedAtAsc(
                        "TRANSACTION",
                        firstId
                );
        assertThat(auditEntries)
                .extracting(AuditLog::getAction)
                .containsExactly(
                        "TRANSACTION_CREATED",
                        "TRANSACTION_UPDATED",
                        "TRANSACTION_SOFT_DELETED"
                );
        String auditDetails = auditEntries.get(1).getDetails();
        if (auditDetails.startsWith("\"")) {
            auditDetails = objectMapper.readValue(auditDetails, String.class);
        }
        JsonNode auditJson = objectMapper.readTree(auditDetails);
        assertThat(auditJson.path("before").path("amount").asText()).isEqualTo("10000.00");
        assertThat(auditJson.path("after").path("amount").asText()).isEqualTo("12000.00");
        assertThat(auditEntries.get(2).getIpAddress()).isNotBlank();
    }

    @Test
    void viewerCanReadButCannotCreateUpdateOrDelete() throws Exception {
        Tokens recorderTokens = login("recorder.test");
        long id = create(recorderTokens, transaction(
                "2026-01-02", "Offering", "INCOME", "1000.00", null, null
        ));
        Tokens viewerTokens = login("viewer.test");

        mockMvc.perform(get("/api/transactions")
                        .header("Authorization", bearer(viewerTokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalElements").value(1));

        mockMvc.perform(get("/api/transactions/{id}", id)
                        .header("Authorization", bearer(viewerTokens)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/transactions/categories")
                        .header("Authorization", bearer(viewerTokens)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/transactions")
                        .header("Authorization", bearer(viewerTokens))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(transaction(
                                "2026-01-03", "Denied", "INCOME", "1.00", null, null
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/transactions/{id}", id)
                        .header("Authorization", bearer(viewerTokens))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(transaction(
                                "2026-01-02", "Denied", "INCOME", "1.00", null, null
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/transactions/{id}", id)
                        .header("Authorization", bearer(viewerTokens)))
                .andExpect(status().isForbidden());
    }

    @Test
    void validatesAmountsRequiredFieldsTypeAndDateRange() throws Exception {
        Tokens tokens = login("recorder.test");

        assertBadCreate(tokens, transaction("2026-01-02", "Zero", "INCOME", "0", null, null));
        assertBadCreate(tokens, transaction("2026-01-02", "Negative", "INCOME", "-1", null, null));
        assertBadCreate(tokens, transaction("2026-01-02", "Too precise", "INCOME", "1.001", null, null));
        assertBadCreate(tokens, transaction("2026-01-02", "Too large", "INCOME", "10000000000000.00", null, null));
        assertBadCreate(tokens, Map.of("description", "Missing fields"));
        assertBadCreate(tokens, transaction("2026-01-02", "Invalid type", "UNKNOWN", "1", null, null));

        mockMvc.perform(get("/api/transactions?from=2026-02-02&to=2026-02-01")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isBadRequest());

        assertThat(transactionRepository.count()).isZero();
    }

    @Test
    void genericSearchCoversFieldsAcrossPagesAndCombinesWithDedicatedFilters() throws Exception {
        Tokens tokens = login("recorder.test");
        long matchingId = create(tokens, transaction(
                "2026-12-10", "Transport grant", "INCOME", "5000.00", "Travel", "REF123"
        ));
        jdbcTemplate.update("""
                INSERT INTO attachments (
                    transaction_id, storage_key, original_filename, mime_type,
                    file_size_bytes, caption, status, storage_provider, uploaded_by, uploaded_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                matchingId,
                "search-evidence-key",
                "transport-receipt.pdf",
                "application/pdf",
                128L,
                "Transport evidence",
                "CONFIRMED",
                "CLOUDINARY",
                recorder.getId(),
                LocalDateTime.now()
        );

        for (int index = 0; index < 20; index++) {
            create(tokens, transaction(
                    "2026-12-11",
                    "Routine office item " + index,
                    "EXPENDITURE",
                    "100.00",
                    "Office",
                    "OFFICE-" + index
            ));
        }

        mockMvc.perform(get("/api/transactions?page=0&size=20")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalElements").value(21))
                .andExpect(jsonPath("$.body.items[?(@.id == " + matchingId + ")]").doesNotExist());

        assertSearchReturnsOnly(tokens, "transPORT");
        assertSearchReturnsOnly(tokens, "travel");
        assertSearchReturnsOnly(tokens, "income");
        assertSearchReturnsOnly(tokens, "5000");
        assertSearchReturnsOnly(tokens, "ref123");
        assertSearchReturnsOnly(tokens, "2026-12-10");

        mockMvc.perform(get("/api/transactions")
                        .param("q", "recorder.test")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalElements").value(21));

        mockMvc.perform(get("/api/transactions")
                        .param("from", "2026-12-10")
                        .param("to", "2026-12-10")
                        .param("missingEvidence", "false")
                        .param("q", "transport")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalElements").value(1))
                .andExpect(jsonPath("$.body.items[0].id").value(matchingId))
                .andExpect(jsonPath("$.body.items[0].missingEvidence").value(false));

        mockMvc.perform(get("/api/transactions")
                        .param("from", "2026-12-10")
                        .param("to", "2026-12-10")
                        .param("missingEvidence", "true")
                        .param("q", "transport")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalElements").value(0));
    }

    @Test
    void categorySuggestionsAndEvidenceFilteringUseActiveAttachments() throws Exception {
        Tokens tokens = login("recorder.test");
        long withEvidence = create(tokens, transaction(
                "2026-01-02", "First donation", "INCOME", "100.00", "Donations", null
        ));
        create(tokens, transaction(
                "2026-01-03", "Second donation", "INCOME", "200.00", "Donations", null
        ));
        create(tokens, transaction(
                "2026-01-04", "Travel", "EXPENDITURE", "50.00", "Travel", null
        ));
        jdbcTemplate.update("""
                INSERT INTO attachments (
                    transaction_id, storage_key, original_filename, mime_type,
                    file_size_bytes, caption, status, storage_provider, uploaded_by, uploaded_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                withEvidence,
                "test-evidence-key",
                "receipt.pdf",
                "application/pdf",
                128L,
                "Receipt",
                "CONFIRMED",
                "CLOUDINARY",
                recorder.getId(),
                LocalDateTime.now()
        );

        mockMvc.perform(get("/api/transactions/categories?q=don")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body[0]").value("Donations"));

        mockMvc.perform(get("/api/transactions?missingEvidence=false")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalElements").value(1))
                .andExpect(jsonPath("$.body.items[0].missingEvidence").value(false))
                .andExpect(jsonPath("$.body.items[0].attachmentCount").value(1));

        mockMvc.perform(get("/api/transactions?missingEvidence=true")
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalElements").value(2));

        mockMvc.perform(get("/api/transactions/{id}", withEvidence)
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.attachments[0].originalFilename").value("receipt.pdf"))
                .andExpect(jsonPath("$.body.attachments[0].uploadedBy.username").value("recorder.test"));
    }

    @Test
    void recorderCanUploadViewDownloadAndSoftDeleteEvidence() throws Exception {
        Tokens tokens = login("recorder.test");
        long transactionId = create(tokens, transaction(
                "2026-03-10", "Transport costs", "EXPENDITURE", "1200.00", "Travel", "BUS-1"
        ));
        byte[] pdf = "%PDF-1.7\nEvidence".getBytes(StandardCharsets.US_ASCII);
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "receipt.pdf",
                "application/pdf",
                pdf
        );
        when(fileStorageService.provider()).thenReturn(StorageProvider.CLOUDINARY);
        when(fileStorageService.upload(any(byte[].class), anyString(), eq("application/pdf")))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(fileStorageService.download(anyString(), eq("application/pdf"), anyBoolean()))
                .thenReturn(pdf);
        doNothing().when(fileStorageService).delete(anyString(), eq("application/pdf"));

        MvcResult uploadResult = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .multipart("/api/transactions/{id}/attachments", transactionId)
                                .file(file)
                                .param("caption", "Transport receipt")
                                .header("Authorization", bearer(tokens))
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.body.originalFilename").value("receipt.pdf"))
                .andExpect(jsonPath("$.body.mimeType").value("application/pdf"))
                .andReturn();
        long attachmentId = objectMapper.readTree(
                uploadResult.getResponse().getContentAsString()
        ).path("body").path("id").asLong();

        mockMvc.perform(get("/api/attachments/{id}", attachmentId)
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .content().contentType("application/pdf"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .content().bytes(pdf));

        mockMvc.perform(get("/api/attachments/{id}/download", attachmentId)
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("Content-Disposition", org.hamcrest.Matchers.containsString(
                                "attachment"
                        )));

        mockMvc.perform(delete("/api/attachments/{id}", attachmentId)
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/attachments/{id}", attachmentId)
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isNotFound());

        verify(fileStorageService).upload(any(byte[].class), anyString(), eq("application/pdf"));
        verify(fileStorageService).delete(anyString(), eq("application/pdf"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_at IS NOT NULL FROM attachments WHERE id = ?",
                Boolean.class,
                attachmentId
        )).isTrue();
    }

    @Test
    void evidenceUploadRejectsMismatchedFileSignatureAndViewerCannotUpload() throws Exception {
        Tokens recorderTokens = login("recorder.test");
        long transactionId = create(recorderTokens, transaction(
                "2026-03-10", "Transport costs", "EXPENDITURE", "1200.00", "Travel", null
        ));
        MockMultipartFile invalidPdf = new MockMultipartFile(
                "file",
                "receipt.pdf",
                "application/pdf",
                "not a PDF".getBytes(StandardCharsets.US_ASCII)
        );

        mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .multipart("/api/transactions/{id}/attachments", transactionId)
                                .file(invalidPdf)
                                .param("caption", "Invalid file")
                                .header("Authorization", bearer(recorderTokens))
                )
                .andExpect(status().isUnsupportedMediaType());

        Tokens viewerTokens = login("viewer.test");
        mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .multipart("/api/transactions/{id}/attachments", transactionId)
                                .file(new MockMultipartFile(
                                        "file",
                                        "receipt.pdf",
                                        "application/pdf",
                                        "%PDF-1.7".getBytes(StandardCharsets.US_ASCII)
                                ))
                                .param("caption", "Receipt")
                                .header("Authorization", bearer(viewerTokens))
                )
                .andExpect(status().isForbidden());

        verifyNoInteractions(fileStorageService);
    }

    @Test
    void recorderCanUploadGeneralEventEvidenceAndViewersCanReadIt() throws Exception {
        Tokens recorderTokens = login("recorder.test");
        YearMonth currentPeriod = YearMonth.now();
        YearMonth transactionPeriod = currentPeriod.minusMonths(1);
        long transactionId = create(recorderTokens, transaction(
                transactionPeriod.atDay(5).toString(),
                "Previous month event",
                "EXPENDITURE",
                "100.00",
                "Events",
                null
        ));
        jdbcTemplate.update("""
                INSERT INTO attachments (
                    transaction_id, storage_key, original_filename, mime_type,
                    file_size_bytes, caption, status, storage_provider, uploaded_by, uploaded_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                transactionId,
                "linked-from-previous-month",
                "previous.pdf",
                "application/pdf",
                12L,
                "Previous month transaction evidence",
                "CONFIRMED",
                "CLOUDINARY",
                recorder.getId(),
                LocalDateTime.now()
        );
        byte[] png = new byte[] {
                (byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 1, 2, 3
        };
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "event.png",
                "image/png",
                png
        );
        when(fileStorageService.provider()).thenReturn(StorageProvider.CLOUDINARY);
        when(fileStorageService.upload(any(byte[].class), anyString(), eq("image/png")))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(fileStorageService.download(anyString(), eq("image/png"), anyBoolean()))
                .thenReturn(png);
        doNothing().when(fileStorageService).delete(anyString(), eq("image/png"));

        MvcResult uploadResult = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .multipart("/api/attachments")
                                .file(file)
                                .param("caption", "Community gathering")
                                .header("Authorization", bearer(recorderTokens))
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.body.transactionId").doesNotExist())
                .andExpect(jsonPath("$.body.originalFilename").value("event.png"))
                .andReturn();
        long attachmentId = objectMapper.readTree(
                uploadResult.getResponse().getContentAsString()
        ).path("body").path("id").asLong();

        mockMvc.perform(get("/api/attachments?page=0&size=10")
                        .header("Authorization", bearer(recorderTokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalElements").value(1))
                .andExpect(jsonPath("$.body.items[0].id").value(attachmentId));

        Tokens viewerTokens = login("viewer.test");
        mockMvc.perform(get("/api/attachments/{id}", attachmentId)
                        .header("Authorization", bearer(viewerTokens)))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .content().bytes(png));

        mockMvc.perform(get("/api/attachments/monthly")
                        .param("year", Integer.toString(currentPeriod.getYear()))
                        .param("month", Integer.toString(currentPeriod.getMonthValue()))
                        .header("Authorization", bearer(viewerTokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body[0].id").value(attachmentId));
        mockMvc.perform(get("/api/attachments/monthly")
                        .param("year", Integer.toString(transactionPeriod.getYear()))
                        .param("month", Integer.toString(transactionPeriod.getMonthValue()))
                        .header("Authorization", bearer(viewerTokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body[0].originalFilename").value("previous.pdf"));

        mockMvc.perform(delete("/api/attachments/{id}", attachmentId)
                        .header("Authorization", bearer(recorderTokens)))
                .andExpect(status().isNoContent());
    }

    private Tokens login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("username", username, "password", PASSWORD))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), Tokens.class);
    }

    private long create(Tokens tokens, Map<String, Object> request) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/transactions")
                        .header("Authorization", bearer(tokens))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .path("body")
                .path("id")
                .asLong();
    }

    private void assertBadCreate(Tokens tokens, Map<String, Object> request) throws Exception {
        mockMvc.perform(post("/api/transactions")
                        .header("Authorization", bearer(tokens))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isBadRequest());
    }

    private void assertSearchReturnsOnly(Tokens tokens, String query) throws Exception {
        mockMvc.perform(get("/api/transactions")
                        .param("q", query)
                        .header("Authorization", bearer(tokens)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.totalElements").value(1))
                .andExpect(jsonPath("$.body.items[0].description").value("Transport grant"));
    }

    private Map<String, Object> transaction(
            String date,
            String description,
            String type,
            String amount,
            String category,
            String referenceNo
    ) {
        Map<String, Object> request = new LinkedHashMap<>();
        if (date != null) {
            request.put("txDate", date);
        }
        if (description != null) {
            request.put("description", description);
        }
        if (type != null) {
            request.put("type", type);
        }
        if (amount != null) {
            request.put("amount", new BigDecimal(amount));
        }
        if (category != null) {
            request.put("category", category);
        }
        if (referenceNo != null) {
            request.put("referenceNo", referenceNo);
        }
        return request;
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    private String bearer(Tokens tokens) {
        return "Bearer " + tokens.accessToken();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Tokens(String accessToken, String refreshToken) {}
}
