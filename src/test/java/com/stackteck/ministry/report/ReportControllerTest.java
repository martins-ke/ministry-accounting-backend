
package com.stackteck.ministry.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.Document;
import com.lowagie.text.Paragraph;
import com.lowagie.text.PageSize;
import com.lowagie.text.pdf.PdfWriter;
import com.stackteck.ministry.audit.AuditLogRepository;
import com.stackteck.ministry.attachment.AttachmentRepository;
import com.stackteck.ministry.attachment.FileStorageService;
import com.stackteck.ministry.attachment.StorageProvider;
import com.stackteck.ministry.auth.RefreshTokenRepository;
import com.stackteck.ministry.auth.Role;
import com.stackteck.ministry.auth.User;
import com.stackteck.ministry.auth.UserRepository;
import com.stackteck.ministry.transaction.TransactionRepository;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:report-api;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.jwt.secret=report-integration-jwt-secret-at-least-32-bytes",
        "app.initial-setup.key=report-integration-setup-key-long-enough",
        "app.cors.allowed-origin=http://localhost:5173",
        "cloudinary.cloud-name=test-cloud",
        "cloudinary.api-key=test-api-key",
        "cloudinary.api-secret=test-api-secret"
})
class ReportControllerTest {

    private static final String PASSWORD = "Recorder-password-123";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final Map<String, byte[]> storedFiles = new HashMap<>();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private AttachmentRepository attachmentRepository;

    @Autowired
    private MonthlyReportRepository reportRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private FileStorageService fileStorageService;

    @BeforeEach
    void setUp() {

        storedFiles.clear();

        reportRepository.deleteAll();
        attachmentRepository.deleteAll();
        transactionRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        auditLogRepository.deleteAll();
        userRepository.deleteAll();

        userRepository.saveAndFlush(new User(
                "report.recorder",
                "Report Recorder",
                passwordEncoder.encode(PASSWORD),
                Role.RECORDER
        ));

        userRepository.saveAndFlush(new User(
                "report.viewer",
                "Report Viewer",
                passwordEncoder.encode(PASSWORD),
                Role.VIEWER
        ));

        when(fileStorageService.provider())
                .thenReturn(StorageProvider.CLOUDINARY);

        when(fileStorageService.download(
                anyString(),
                anyString(),
                anyBoolean()
        )).thenAnswer(invocation -> {

            byte[] contents = storedFiles.get(
                    invocation.getArgument(0)
            );

            if (contents == null) {
                throw new IllegalStateException(
                        "File not found in test storage"
                );
            }

            return contents;
        });

        when(fileStorageService.upload(
                any(byte[].class),
                anyString(),
                anyString()
        )).thenAnswer(invocation -> {

            String key = invocation.getArgument(1);
            storedFiles.put(key, invocation.getArgument(0));

            return key;
        });
    }

    @Test
    void emptyDraftCanSaveNotesAndFinalizeAsAnImmutablePdf()
            throws Exception {

        Tokens recorderTokens = login("report.recorder");

        mockMvc.perform(get("/api/reports"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/reports")
                        .header(
                                "Authorization",
                                bearer(login("report.viewer"))
                        ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.reports").isEmpty());

        MvcResult generated = mockMvc.perform(
                        post("/api/reports/generate")
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "year", 2026,
                                        "month", 3
                                )))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.status").value("DRAFT"))
                .andExpect(jsonPath("$.body.openingBalance").value(0.0))
                .andExpect(jsonPath("$.body.totalIncome").value(0.0))
                .andExpect(jsonPath("$.body.totalExpenditure").value(0.0))
                .andExpect(jsonPath("$.body.closingBalance").value(0.0))
                .andExpect(jsonPath("$.body.transactions").isEmpty())
                .andReturn();

        long reportId = reportId(generated);

        // Finalization must fail until report details are saved.
        mockMvc.perform(
                        post("/api/reports/{id}/finalize", reportId)
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "reportedBy", "Report Recorder",
                                        "signedBy", "",
                                        "approvedBy", ""
                                )))
                )
                .andExpect(status().isConflict());

        // Save the additional report information.
        saveReportDetails(recorderTokens, reportId, 3);

        // Details must be returned when the draft is retrieved.
        mockMvc.perform(
                        get("/api/reports/{id}", reportId)
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.body.reportDetails.referenceNumber"
                ).value(referenceNumber(3)));

        mockMvc.perform(
                        put("/api/reports/{id}/notes", reportId)
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "notes",
                                        "No transactions this month."
                                )))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.notes")
                        .value("No transactions this month."));

        // Finalization should now succeed.
        mockMvc.perform(
                        post("/api/reports/{id}/finalize", reportId)
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "reportedBy", "Report Recorder",
                                        "signedBy", "",
                                        "approvedBy", ""
                                )))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.status").value("FINALIZED"))
                .andExpect(jsonPath("$.body.pdfAvailable").value(true))
                .andExpect(jsonPath("$.body.finalizedBy")
                        .value("Report Recorder"))
                .andExpect(jsonPath(
                        "$.body.reportDetails.referenceNumber"
                ).value(referenceNumber(3)))
                .andExpect(jsonPath(
                        "$.body.reportDetails.actualBankBalance"
                ).value(900.45));

        byte[] preservedPdf = storedFiles.entrySet()
                .stream()
                .filter(entry ->
                        entry.getKey().startsWith("reports/")
                )
                .map(Map.Entry::getValue)
                .findFirst()
                .orElseThrow();

        try (var document = Loader.loadPDF(preservedPdf)) {

            String text = new PDFTextStripper().getText(document);

            assertThat(text)
                    .contains("MONTHLY FINANCIAL REPORT")
                    .contains("No transactions this month.")
                    .contains(referenceNumber(3))
                    .contains("Actual bank balance")
                    .contains("900.45");
        }

        // Draft notes cannot be changed after finalization.
        mockMvc.perform(
                        put("/api/reports/{id}/notes", reportId)
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "notes",
                                        "Changed after finalization"
                                )))
                )
                .andExpect(status().isConflict());

        // Repeated finalization must not replace the original signatory.
        mockMvc.perform(
                        post("/api/reports/{id}/finalize", reportId)
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "reportedBy", "Changed",
                                        "signedBy", "",
                                        "approvedBy", ""
                                )))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.reportedBy")
                        .value("Report Recorder"));

        // Download the preserved PDF.
        MvcResult downloaded = mockMvc.perform(
                        get("/api/reports/monthly/download")
                                .param("year", "2026")
                                .param("month", "3")
                                .header(
                                        "Authorization",
                                        bearer(login("report.viewer"))
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        org.springframework.test.web.servlet.result
                                .MockMvcResultMatchers
                                .content()
                                .contentType("application/pdf")
                )
                .andReturn();

        assertThat(downloaded.getResponse().getContentAsByteArray())
                .isEqualTo(preservedPdf);

        // Revise the footnote and regenerate the finalized PDF.
        mockMvc.perform(
                        put("/api/reports/{id}", reportId)
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "footnote",
                                        "Revised ministry update.",
                                        "reportDetails",
                                        reportDetailsRequest(3).get("reportDetails")
                                )))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.status").value("FINALIZED"))
                .andExpect(jsonPath("$.body.notes")
                        .value("Revised ministry update."))
                .andExpect(jsonPath(
                        "$.body.reportDetails.referenceNumber"
                ).value(referenceNumber(3)))
                .andExpect(jsonPath(
                        "$.body.reportDetails.actualBankBalance"
                ).value(900.45));

        MvcResult revisedDownload = mockMvc.perform(
                        get("/api/reports/monthly/download")
                                .param("year", "2026")
                                .param("month", "3")
                                .header(
                                        "Authorization",
                                        bearer(login("report.viewer"))
                                )
                )
                .andExpect(status().isOk())
                .andReturn();

        try (var document = Loader.loadPDF(
                revisedDownload.getResponse().getContentAsByteArray()
        )) {

            String text = new PDFTextStripper().getText(document);

            assertThat(text)
                    .contains("Revised ministry update.")
                    .contains(referenceNumber(3))
                    .contains("900.45");
        }
    }

    @Test
    void reportUsesCarryOverAndMonthTotalsAndKeepsItsSnapshotAfterLedgerChanges()
            throws Exception {

        Tokens recorderTokens = login("report.recorder");

        create(
                recorderTokens,
                transaction(
                        "2026-02-28",
                        "Opening donation",
                        "INCOME",
                        "1500.50"
                )
        );

        create(
                recorderTokens,
                transaction(
                        "2026-03-01",
                        "First day income",
                        "INCOME",
                        "1000.20"
                )
        );

        long deletedId = create(
                recorderTokens,
                transaction(
                        "2026-03-15",
                        "Deleted donation",
                        "INCOME",
                        "100.00"
                )
        );

        create(
                recorderTokens,
                transaction(
                        "2026-03-31",
                        "Last day expense",
                        "EXPENDITURE",
                        "125.05"
                )
        );

        create(
                recorderTokens,
                transaction(
                        "2026-04-01",
                        "Next month income",
                        "INCOME",
                        "500.00"
                )
        );

        mockMvc.perform(
                        delete("/api/transactions/{id}", deletedId)
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                )
                .andExpect(status().isNoContent());

        MvcResult generated = mockMvc.perform(
                        post("/api/reports/generate")
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "year", 2026,
                                        "month", 3
                                )))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.openingBalance")
                        .value(1500.50))
                .andExpect(jsonPath("$.body.totalIncome")
                        .value(1000.20))
                .andExpect(jsonPath("$.body.totalExpenditure")
                        .value(125.05))
                .andExpect(jsonPath("$.body.closingBalance")
                        .value(2375.65))
                .andExpect(jsonPath("$.body.transactions.length()")
                        .value(2))
                .andReturn();

        long reportId = reportId(generated);

        // Generating the same monthly report must return the existing draft.
        mockMvc.perform(
                        post("/api/reports/generate")
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "year", 2026,
                                        "month", 3
                                )))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.id").value(reportId));

        assertThat(reportRepository.count()).isEqualTo(1);

        // Save details before finalization.
        saveReportDetails(recorderTokens, reportId, 3);

        MvcResult finalized = mockMvc.perform(
                        post("/api/reports/{id}/finalize", reportId)
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "reportedBy", "Report Recorder",
                                        "signedBy", "",
                                        "approvedBy", ""
                                )))
                )
                .andExpect(status().isOk())
                .andReturn();

        JsonNode finalizedBody = objectMapper
                .readTree(finalized.getResponse().getContentAsString())
                .path("body");

        assertThat(finalizedBody.path("totalIncome").asDouble())
                .isEqualTo(1000.20);

        assertThat(finalizedBody.path("closingBalance").asDouble())
                .isEqualTo(2375.65);

        assertThat(finalizedBody.path("reportDetails")
                .path("actualBankBalance").asDouble())
                .isEqualTo(900.45);

        // Change the ledger after finalization.
        long newTransaction = create(
                recorderTokens,
                transaction(
                        "2026-03-20",
                        "Later income",
                        "INCOME",
                        "500.00"
                )
        );

        mockMvc.perform(
                        put("/api/transactions/{id}", newTransaction)
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(transaction(
                                        "2026-03-20",
                                        "Updated later income",
                                        "INCOME",
                                        "750.00"
                                )))
                )
                .andExpect(status().isOk());

        // The finalized financial snapshot and additional details remain fixed.
        mockMvc.perform(
                        get("/api/reports/{id}", reportId)
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.status").value("FINALIZED"))
                .andExpect(jsonPath("$.body.totalIncome").value(1000.20))
                .andExpect(jsonPath("$.body.closingBalance").value(2375.65))
                .andExpect(jsonPath("$.body.transactions.length()").value(2))
                .andExpect(jsonPath(
                        "$.body.reportDetails.referenceNumber"
                ).value(referenceNumber(3)))
                .andExpect(jsonPath(
                        "$.body.reportDetails.actualBankBalance"
                ).value(900.45));
    }

    @Test
    void viewerCanReadButCannotGenerateOrEditReports()
            throws Exception {

        Tokens recorderTokens = login("report.recorder");
        Tokens viewerTokens = login("report.viewer");

        MvcResult generated = mockMvc.perform(
                        post("/api/reports/generate")
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "year", 2026,
                                        "month", 1
                                )))
                )
                .andExpect(status().isOk())
                .andReturn();

        long reportId = reportId(generated);

        mockMvc.perform(
                        get("/api/reports/{id}", reportId)
                                .header(
                                        "Authorization",
                                        bearer(viewerTokens)
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.status").value("DRAFT"));

        mockMvc.perform(
                        post("/api/reports/generate")
                                .header(
                                        "Authorization",
                                        bearer(viewerTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "year", 2026,
                                        "month", 2
                                )))
                )
                .andExpect(status().isForbidden());

        mockMvc.perform(
                        put("/api/reports/{id}/notes", reportId)
                                .header(
                                        "Authorization",
                                        bearer(viewerTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "notes",
                                        "Viewer edit"
                                )))
                )
                .andExpect(status().isForbidden());

        mockMvc.perform(
                        put("/api/reports/{id}/details", reportId)
                                .header(
                                        "Authorization",
                                        bearer(viewerTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(reportDetailsRequest(1)))
                )
                .andExpect(status().isForbidden());

        mockMvc.perform(
                        post("/api/reports/{id}/finalize", reportId)
                                .header(
                                        "Authorization",
                                        bearer(viewerTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "reportedBy", "Viewer",
                                        "signedBy", "",
                                        "approvedBy", ""
                                )))
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void pdfEvidenceIsFetchedPrivatelyAndAppendedWithItsTransactionLabel()
            throws Exception {

        Tokens recorderTokens = login("report.recorder");

        long transactionId = create(
                recorderTokens,
                transaction(
                        "2026-05-04",
                        "Community food purchase",
                        "EXPENDITURE",
                        "220.10"
                )
        );

        byte[] invoice = samplePdf("Food supplier invoice");

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "invoice.pdf",
                "application/pdf",
                invoice
        );

        storedFiles.put(
                "transactions/" + transactionId + "/invoice.pdf",
                invoice
        );

        mockMvc.perform(
                        org.springframework.test.web.servlet.request
                                .MockMvcRequestBuilders
                                .multipart(
                                        "/api/transactions/{id}/attachments",
                                        transactionId
                                )
                                .file(file)
                                .param("caption", "Food supplier invoice")
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                )
                .andExpect(status().isCreated());

        MvcResult generated = mockMvc.perform(
                        post("/api/reports/generate")
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "year", 2026,
                                        "month", 5
                                )))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.attachments.length()").value(1))
                .andExpect(jsonPath(
                        "$.body.transactions[0].evidenceAvailable"
                ).value(true))
                .andReturn();

        long reportId = reportId(generated);

        saveReportDetails(recorderTokens, reportId, 5);

        mockMvc.perform(
                        post("/api/reports/{id}/finalize", reportId)
                                .header(
                                        "Authorization",
                                        bearer(recorderTokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "reportedBy", "Report Recorder",
                                        "signedBy", "",
                                        "approvedBy", ""
                                )))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body.status").value("FINALIZED"));

        byte[] finalPdf = storedFiles.entrySet()
                .stream()
                .filter(entry ->
                        entry.getKey().startsWith("reports/")
                )
                .map(Map.Entry::getValue)
                .findFirst()
                .orElseThrow();

        try (var document = Loader.loadPDF(finalPdf)) {

            String text = new PDFTextStripper().getText(document);

            assertThat(document.getNumberOfPages())
                    .isGreaterThan(2);

            assertThat(text)
                    .contains("Community food purchase")
                    .contains("Food supplier invoice")
                    .contains("invoice.pdf")
                    .contains(referenceNumber(5));
        }
    }

    private MvcResult saveReportDetails(
            Tokens tokens,
            long reportId,
            int month
    ) throws Exception {

        return mockMvc.perform(
                        put("/api/reports/{id}/details", reportId)
                                .header(
                                        "Authorization",
                                        bearer(tokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(reportDetailsRequest(month)))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.body.reportDetails.referenceNumber"
                ).value(referenceNumber(month)))
                .andExpect(jsonPath(
                        "$.body.reportDetails.actualBankBalance"
                ).value(900.45))
                .andReturn();
    }

    private Map<String, Object> reportDetailsRequest(int month) {

        return Map.of(
                "reportDetails",
                Map.of(
                        "referenceNumber",
                        referenceNumber(month), 

                        "preparationDate",
                        String.format("2026-%02d-16", month),

                        "recipientName",
                        "Gary Stenberg",

                        "recipientDesignation",
                        "Administrative Director (HHGM)",

                        "postalAddress",
                        "P.O. Box 100, Eldoret, Kenya",
 
                        "telephone",
                        "+254700000000",

                        "email",
                        "ministry@example.org",

                        "website",
                        "https://example.org",

                        "actualBankBalance",
                        new BigDecimal("900.45"),

                        "bankBalanceDate",
                        java.time.YearMonth.of(2026, month)
                                .atEndOfMonth()
                                .toString()
                )
        );
    }

    private String referenceNumber(int month) {
        return "013/GCM/"
                + java.time.Month.of(month).name()
                + "/F/R/2026";
    }

    private Tokens login(String username) throws Exception {

        MvcResult result = mockMvc.perform(
                        post("/api/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "username", username,
                                        "password", PASSWORD
                                )))
                )
                .andExpect(status().isOk())
                .andReturn();

        return objectMapper.readValue(
                result.getResponse().getContentAsString(),
                Tokens.class
        );
    }

    private long create(
            Tokens tokens,
            Map<String, Object> request
    ) throws Exception {

        MvcResult result = mockMvc.perform(
                        post("/api/transactions")
                                .header(
                                        "Authorization",
                                        bearer(tokens)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(request))
                )
                .andExpect(status().isCreated())
                .andReturn();

        return objectMapper.readTree(
                        result.getResponse().getContentAsString()
                )
                .path("body")
                .path("id")
                .asLong();
    }

    private long reportId(MvcResult result) throws Exception {

        JsonNode body = objectMapper
                .readTree(result.getResponse().getContentAsString())
                .path("body");

        return body.path("id").asLong();
    }

    private Map<String, Object> transaction(
            String date,
            String description,
            String type,
            String amount
    ) {

        return Map.of(
                "txDate", date,
                "description", description,
                "type", type,
                "amount", new BigDecimal(amount)
        );
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    private String bearer(Tokens tokens) {
        return "Bearer " + tokens.accessToken();
    }

    private byte[] samplePdf(String text) throws Exception {

        try (ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {

            Document document = new Document(PageSize.A4);

            PdfWriter.getInstance(document, output);

            document.open();
            document.add(new Paragraph(text));
            document.close();

            return output.toByteArray();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Tokens(
            String accessToken,
            String refreshToken
    ) {}
}
