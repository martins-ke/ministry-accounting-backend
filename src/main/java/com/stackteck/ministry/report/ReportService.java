
package com.stackteck.ministry.report;

import com.stackteck.ministry.attachment.AttachmentService;
import com.stackteck.ministry.attachment.AttachmentService.AttachmentContent;
import com.stackteck.ministry.attachment.FileStorageService;
import com.stackteck.ministry.attachment.StorageException;
import com.stackteck.ministry.audit.AuditLogService;
import com.stackteck.ministry.auth.User;
import com.stackteck.ministry.auth.UserRepository;
import com.stackteck.ministry.report.ReportDtos.CategoryAmount;
import com.stackteck.ministry.report.ReportDtos.EvidenceReference;
import com.stackteck.ministry.report.ReportDtos.FinalizeReportRequest;
import com.stackteck.ministry.report.ReportDtos.MonthlyReportList;
import com.stackteck.ministry.report.ReportDtos.MonthlyReportListItem;
import com.stackteck.ministry.report.ReportDtos.MonthlyReportResponse;
import com.stackteck.ministry.report.ReportDtos.ReportDetails;
import com.stackteck.ministry.report.ReportDtos.ReportSnapshot;
import com.stackteck.ministry.report.ReportDtos.ReportTransaction;
import com.stackteck.ministry.report.ReportDtos.UpdateReportDetailsRequest;
import com.stackteck.ministry.report.ReportDtos.UpdateReportNotesRequest;
import com.stackteck.ministry.report.ReportDtos.UpdateReportRequest;
import com.stackteck.ministry.transaction.TransactionDtos.TransactionPageResponse;
import com.stackteck.ministry.transaction.TransactionDtos.TransactionRow;
import com.stackteck.ministry.transaction.TransactionService;
import com.stackteck.ministry.transaction.TransactionType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class ReportService {
	private static final Logger log = LoggerFactory.getLogger(java.lang.invoke.MethodHandles.lookup().lookupClass());

    private static final String REPORT_ENTITY = "MONTHLY_REPORT";
    private static final String PDF_MIME_TYPE = "application/pdf";
    private static final int TRANSACTION_PAGE_SIZE = 100;
    private static final ZoneId REPORT_ZONE = ZoneId.of("Africa/Nairobi");
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private final MonthlyReportRepository reportRepository;
    private final TransactionService transactionService;
    private final AttachmentService attachmentService;
    private final FileStorageService fileStorageService;
    private final ReportPdfService reportPdfService;
    private final UserRepository userRepository;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;
    private final String ministryName;
    private final String currency;

    public ReportService(
            MonthlyReportRepository reportRepository,
            TransactionService transactionService,
            AttachmentService attachmentService,
            FileStorageService fileStorageService,
            ReportPdfService reportPdfService,
            UserRepository userRepository,
            AuditLogService auditLogService,
            ObjectMapper objectMapper,
            @Value("${app.ministry-name}") String ministryName,
            @Value("${app.currency:KES}") String currency
    ) {
        this.reportRepository = reportRepository;
        this.transactionService = transactionService;
        this.attachmentService = attachmentService;
        this.fileStorageService = fileStorageService;
        this.reportPdfService = reportPdfService;
        this.userRepository = userRepository;
        this.auditLogService = auditLogService;
        this.objectMapper = objectMapper;
        this.ministryName = ministryName;
        this.currency = currency;
    }

    // =========================================================
    // REPORT GENERATION
    // =========================================================

    @Transactional
    public MonthlyReportResponse generate(
            User authenticatedUser,
            int year,
            int month,
            String initialNotes,
            String ipAddress
    ) {
        YearMonth period = period(year, month);
        User recorder = requireUser(authenticatedUser);

        MonthlyReport report = reportRepository
                .findByPeriodForUpdate(year, month)
                .orElse(null);

        if (report != null) {
            rejectLegacy(report);
            return toResponse(report);
        }

        report = new MonthlyReport(
                period.getYear(),
                period.getMonthValue(),
                recorder
        );

        String notes = normalizeOptionalText(initialNotes);
        report.updateNotes(notes);

        try {
            reportRepository.saveAndFlush(report);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A report for this month was created by another request. Refresh the report list.",
                    exception
            );
        }

        auditLogService.record(
                recorder,
                "REPORT_GENERATED",
                REPORT_ENTITY,
                report.getId(),
                Map.of("year", year, "month", month),
                ipAddress
        );

        return toResponse(report);
    }

    // =========================================================
    // REPORT RETRIEVAL
    // =========================================================

    @Transactional(readOnly = true)
    public MonthlyReportList list() {
        return new MonthlyReportList(
                reportRepository.findAllByOrderByReportYearDescReportMonthDesc()
                        .stream()
                        .map(report -> new MonthlyReportListItem(
                                report.getId(),
                                report.getReportYear(),
                                report.getReportMonth(),
                                report.getStatus(),
                                report.getExportedAt().toString(),
                                report.getFinalizedAt() == null
                                        ? null
                                        : report.getFinalizedAt().toString(),
                                report.getFinalPdfStorageKey() != null
                        ))
                        .toList()
        );
    }

    @Transactional(readOnly = true)
    public MonthlyReportResponse get(Long reportId) {
        MonthlyReport report = findReport(reportId);
        rejectLegacy(report);
        return toResponse(report);
    }

    @Transactional(readOnly = true)
    public MonthlyReportResponse preview(int year, int month) {
        YearMonth period = period(year, month);

        MonthlyReport saved = reportRepository
                .findByReportYearAndReportMonth(
                        period.getYear(),
                        period.getMonthValue()
                )
                .orElse(null);

        if (saved != null && saved.getStatus() == ReportStatus.FINALIZED) {
            return toResponse(saved);
        }

        if (saved != null) {
            rejectLegacy(saved);
            return toResponse(saved);
        }

        ReportSnapshot snapshot = buildSnapshot(
                period.getYear(),
                period.getMonthValue(),
                null,
                "",
                "",
                "",
                null
        );

        return response(
                null,
                ReportStatus.DRAFT,
                snapshot,
                null,
                null,
                "",
                "",
                "",
                null,
                false
        );
    }

    // =========================================================
    // DRAFT REPORT UPDATES
    // =========================================================

    @Transactional
    public MonthlyReportResponse updateDetails(
            Long reportId,
            UpdateReportDetailsRequest request,
            User authenticatedUser,
            String ipAddress
    ) {
        User recorder = requireUser(authenticatedUser);
        MonthlyReport report = lockReport(reportId);

        requireDraft(report);

        ReportDetails details = normalizeDetails(
                request.reportDetails()
        );

        report.updateReportDetails(serializeDetails(details));
        reportRepository.flush();

        auditLogService.record(
                recorder,
                "REPORT_DETAILS_UPDATED",
                REPORT_ENTITY,
                reportId,
                Map.of("reportDetailsUpdated", true),
                ipAddress
        );

        return toResponse(report);
    }

    @Transactional
    public MonthlyReportResponse updateNotes(
            Long reportId,
            UpdateReportNotesRequest request,
            User authenticatedUser,
            String ipAddress
    ) {
        User recorder = requireUser(authenticatedUser);
        MonthlyReport report = lockReport(reportId);

        requireDraft(report);

        String notes = normalizeOptionalText(request.notes());

        report.updateNotes(notes);
        reportRepository.flush();

        auditLogService.record(
                recorder,
                "REPORT_NOTES_UPDATED",
                REPORT_ENTITY,
                reportId,
                Map.of("notesUpdated", true),
                ipAddress
        );

        return toResponse(report);
    }

    // =========================================================
    // REPORT FINALIZATION
    // =========================================================

    @Transactional
    public MonthlyReportResponse finalizeReport(
            Long reportId,
            FinalizeReportRequest request,
            User authenticatedUser,
            String ipAddress
    ) {
        User recorder = requireUser(authenticatedUser);
        MonthlyReport report = lockReport(reportId);

        if (report.getStatus() == ReportStatus.FINALIZED) {
            return toResponse(report);
        }

        rejectLegacy(report);
        requireDraft(report);

        ReportDetails details = deserializeDetails(
                report.getReportDetailsJson()
        );

        if (details == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Complete and save the report details before finalizing."
            );
        }

        ReportSnapshot snapshot = buildSnapshot(
                report.getReportYear(),
                report.getReportMonth(),
                report.getSummaryNotes(),
                request.reportedBy().trim(),
                normalize(request.signedBy()),
                normalize(request.approvedBy()),
                details
        );

        byte[] pdf = generateReportPdf(recorder, snapshot);

        String storedKey = storeReportPdf(report, pdf);

        boolean finalized = false;

        try {
            report.finalizeReport(
                    serialize(snapshot),
                    storedKey,
                    snapshot.reportedBy(),
                    snapshot.signedBy(),
                    snapshot.approvedBy(),
                    recorder
            );

            reportRepository.flush();

            auditLogService.record(
                    recorder,
                    "REPORT_FINALIZED",
                    REPORT_ENTITY,
                    reportId,
                    Map.of(
                            "year", report.getReportYear(),
                            "month", report.getReportMonth(),
                            "attachmentCount", snapshot.attachments().size()
                    ),
                    ipAddress
            );

            finalized = true;
            return toResponse(report);

        } finally {
            if (!finalized) {
                deleteUploadedPdf(storedKey);
            }
        }
    }

    // =========================================================
    // UNIFIED FINALIZED REPORT UPDATE
    // =========================================================

        // =========================================================
    // UNIFIED FINALIZED REPORT UPDATE
    // =========================================================

    @Transactional
    public MonthlyReportResponse updateReport(
            Long reportId,
            UpdateReportRequest request,
            User authenticatedUser,
            String ipAddress
    ) {
        User recorder = requireUser(authenticatedUser);
        MonthlyReport report = lockReport(reportId);

        requireFinalized(report);

        String footnote = normalizeRequiredFootnote(
                request.footnote()
        );

        ReportDetails details = normalizeDetails(
                request.reportDetails()
        );

        ReportSnapshot existingSnapshot = deserialize(
                report.getSnapshotJson()
        );

        ReportSnapshot revisedSnapshot = copySnapshotWithUpdates(
                existingSnapshot,
                footnote,
                details
        );

        byte[] revisedPdf = generateReportPdf(
                recorder,
                revisedSnapshot
        );

        String newStorageKey = storeReportPdf(
                report,
                revisedPdf
        );

        boolean updated = false;

        try {
            report.updateFinalizedReport(
                    serialize(revisedSnapshot),
                    serializeDetails(details),
                    footnote,
                    newStorageKey
            );

            reportRepository.flush();

            auditLogService.record(
                    recorder,
                    "REPORT_UPDATED",
                    REPORT_ENTITY,
                    reportId,
                    Map.of(
                            "footnoteUpdated", true,
                            "reportDetailsUpdated", true,
                            "pdfRegenerated", true
                    ),
                    ipAddress
            );

            updated = true;

            return toResponse(report);

        } finally {
            if (!updated) {
                deleteUploadedPdf(newStorageKey);
            }
        }
    }

    // =========================================================
    // FINALIZED REPORT DOWNLOAD
    // =========================================================

    @Transactional(readOnly = true)
	public ReportDownload downloadFinalized(
	        int year,
	        int month,
	        String ipAddress
	) {
	    YearMonth period = period(year, month);
	
	    MonthlyReport report = reportRepository
	            .findByReportYearAndReportMonth(
	                    period.getYear(),
	                    period.getMonthValue()
	            )
	            .orElseThrow(() -> new ResponseStatusException(
	                    HttpStatus.NOT_FOUND,
	                    "No report exists for the selected month"
	            ));
	
	    rejectLegacy(report);
	
	    if (report.getStatus() != ReportStatus.FINALIZED
	            || report.getFinalPdfStorageKey() == null) {
	        throw new ResponseStatusException(
	                HttpStatus.CONFLICT,
	                "Finalize this draft before downloading its PDF."
	        );
	    }
	
	    byte[] contents;
	
	    try {
	        contents = fileStorageService.download(
	                report.getFinalPdfStorageKey(),
	                PDF_MIME_TYPE,
	                true
	        );
	    } catch (StorageException exception) {
	        if (isStorageUnreachable(exception)) {
	            log.warn("Finalized PDF download failed, storage unreachable. reportId={}, period={}",
	                    report.getId(), period, exception);
	            throw new ResponseStatusException(
	                    HttpStatus.SERVICE_UNAVAILABLE,
	                    "The finalized PDF could not be retrieved from private storage. Check your internet connection and try again.",
	                    exception
	            );
	        }
	
	        log.error("Finalized PDF download failed in private storage. reportId={}, period={}",
	                report.getId(), period, exception);
	        throw new ResponseStatusException(
	                HttpStatus.BAD_GATEWAY,
	                "The finalized PDF could not be retrieved from private storage.",
	                exception
	        );
	    }
	
	    if (contents == null || contents.length == 0) {
	        log.error("Private storage returned an empty finalized PDF. reportId={}, period={}",
	                report.getId(), period);
	        throw new ResponseStatusException(
	                HttpStatus.BAD_GATEWAY,
	                "Private report storage returned an empty PDF."
	        );
	    }
	
	    return new ReportDownload(
	            contents,
	            "HHM-Kenya-Report-" + year + "-"
	                    + String.format("%02d", month) + ".pdf",
	            report.getId()
	    );
	}
	
	private boolean isStorageUnreachable(Throwable exception) {
	    Throwable cause = exception;
	    while (cause != null) {
	        if (cause instanceof org.springframework.web.client.ResourceAccessException
	                || cause instanceof java.net.UnknownHostException
	                || cause instanceof java.net.ConnectException
	                || cause instanceof java.net.SocketTimeoutException) {
	            return true;
	        }
	        cause = cause.getCause();
	    }
	    return false;
}

    // =========================================================
    // PDF EXPORT AUDIT
    // =========================================================

    @Transactional
    public void recordPdfExport(
            Long reportId,
            User authenticatedUser,
            String ipAddress
    ) {
        User user = requireUser(authenticatedUser);
        MonthlyReport report = findReport(reportId);

        auditLogService.record(
                user,
                "REPORT_PDF_EXPORTED",
                REPORT_ENTITY,
                reportId,
                Map.of(
                        "year", report.getReportYear(),
                        "month", report.getReportMonth()
                ),
                ipAddress
        );
    }

    // =========================================================
    // RESPONSE MAPPING
    // =========================================================

    private MonthlyReportResponse toResponse(MonthlyReport report) {
        ReportSnapshot snapshot;

        if (report.getStatus() == ReportStatus.FINALIZED) {
            ReportSnapshot savedSnapshot = deserialize(
                    report.getSnapshotJson()
            );

            ReportDetails currentDetails = deserializeDetails(
                    report.getReportDetailsJson()
            );

            if (currentDetails == null) {
                currentDetails = savedSnapshot.reportDetails();
            }

            String currentFootnote = report.getSummaryNotes() == null
                    ? savedSnapshot.notes()
                    : report.getSummaryNotes();

            snapshot = copySnapshotWithUpdates(
                    savedSnapshot,
                    currentFootnote,
                    currentDetails
            );

        } else {
            snapshot = buildSnapshot(
                    report.getReportYear(),
                    report.getReportMonth(),
                    report.getSummaryNotes(),
                    report.getReportedBy(),
                    report.getSignedBy(),
                    report.getApprovedBy(),
                    deserializeDetails(report.getReportDetailsJson())
            );
        }

        return response(
                report.getId(),
                report.getStatus(),
                snapshot,
                report.getExportedAt().toString(),
                report.getFinalizedAt() == null
                        ? null
                        : report.getFinalizedAt().toString(),
                report.getReportedBy(),
                report.getSignedBy(),
                report.getApprovedBy(),
                report.getFinalizedBy() == null
                        ? null
                        : report.getFinalizedBy().getFullName(),
                report.getFinalPdfStorageKey() != null
        );
    }

    private MonthlyReportResponse response(
            Long id,
            ReportStatus status,
            ReportSnapshot snapshot,
            String exportedAt,
            String finalizedAt,
            String reportedBy,
            String signedBy,
            String approvedBy,
            String finalizedBy,
            boolean pdfAvailable
    ) {
        return new MonthlyReportResponse(
                id,
                snapshot.year(),
                snapshot.month(),
                status,
                snapshot.ministryName(),
                snapshot.currency(),
                snapshot.generatedAt(),
                snapshot.reportDetails(),
                snapshot.openingBalance(),
                snapshot.totalIncome(),
                snapshot.totalExpenditure(),
                snapshot.closingBalance(),
                snapshot.missingEvidenceCount(),
                snapshot.incomeByCategory(),
                snapshot.expenditureByCategory(),
                snapshot.transactions(),
                snapshot.attachments(),
                snapshot.warnings(),
                snapshot.notes(),
                reportedBy,
                signedBy,
                approvedBy,
                exportedAt,
                finalizedAt,
                finalizedBy,
                pdfAvailable
        );
    }

    // =========================================================
    // SNAPSHOT CREATION AND REVISION
    // =========================================================

    private ReportSnapshot buildSnapshot(
            int year,
            int month,
            String notes,
            String reportedBy,
            String signedBy,
            String approvedBy,
            ReportDetails reportDetails
    ) {
        YearMonth period = period(year, month);

        List<TransactionRow> rows = loadTransactionRows(period);

        TransactionPageResponse totals = transactionService.list(
                period,
                null,
                null,
                null,
                null,
                null,
                null,
                0,
                TRANSACTION_PAGE_SIZE
        );

        List<EvidenceReference> attachments = attachmentService
                .listForMonthlyReport(
                        period.getYear(),
                        period.getMonthValue()
                )
                .stream()
                .map(item -> {
                    TransactionRow transaction = item.transactionId() == null
                            ? null
                            : rows.stream()
                                    .filter(row -> row.id().equals(item.transactionId()))
                                    .findFirst()
                                    .orElse(null);

                    return new EvidenceReference(
                            item.id(),
                            item.transactionId(),
                            transaction == null
                                    ? null
                                    : transaction.description(),
                            transaction == null
                                    ? null
                                    : transaction.referenceNo(),
                            transaction == null
                                    ? null
                                    : transaction.txDate().toString(),
                            item.mimeType(),
                            item.originalFilename(),
                            item.caption(),
                            item.uploadedAt().toString()
                    );
                })
                .toList();

        Map<Long, List<EvidenceReference>> evidenceByTransaction =
                new HashMap<>();

        for (EvidenceReference attachment : attachments) {
            if (attachment.transactionId() != null) {
                evidenceByTransaction.computeIfAbsent(
                        attachment.transactionId(),
                        ignored -> new ArrayList<>()
                ).add(attachment);
            }
        }

        List<ReportTransaction> transactions = rows.stream()
                .map(row -> new ReportTransaction(
                        row.id(),
                        row.txDate().toString(),
                        row.referenceNo(),
                        row.description(),
                        row.category(),
                        row.type(),
                        money(row.amount()),
                        !row.missingEvidence(),
                        evidenceByTransaction.getOrDefault(
                                row.id(),
                                List.of()
                        )
                ))
                .toList();

        Map<String, BigDecimal> income =
                new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        Map<String, BigDecimal> expenditure =
                new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        for (ReportTransaction transaction : transactions) {
            String category = transaction.category() == null
                    || transaction.category().isBlank()
                    ? "Uncategorized"
                    : transaction.category();

            Map<String, BigDecimal> target =
                    transaction.type() == TransactionType.INCOME
                            ? income
                            : expenditure;

            target.merge(
                    category,
                    transaction.amount(),
                    BigDecimal::add
            );
        }

        int missingEvidence = (int) transactions.stream()
                .filter(transaction -> !transaction.evidenceAvailable())
                .count();

        List<String> warnings = missingEvidence == 0
                ? List.of()
                : List.of(
                        missingEvidence
                                + " transaction(s) in this report have no confirmed evidence."
                );

        return new ReportSnapshot(
                year,
                month,
                ministryName,
                currency,
                LocalDateTime.now(REPORT_ZONE).toString(),
                reportDetails,
                money(totals.openingBalance()),
                money(totals.periodIncome()),
                money(totals.periodExpenditure()),
                money(totals.closingBalance()),
                missingEvidence,
                categoryAmounts(income),
                categoryAmounts(expenditure),
                transactions,
                attachments,
                warnings,
                notes,
                reportedBy,
                signedBy,
                approvedBy
        );
    }

    private ReportSnapshot copySnapshotWithUpdates(
            ReportSnapshot snapshot,
            String footnote,
            ReportDetails details
    ) {
        return new ReportSnapshot(
                snapshot.year(),
                snapshot.month(),
                snapshot.ministryName(),
                snapshot.currency(),
                snapshot.generatedAt(),
                details,
                snapshot.openingBalance(),
                snapshot.totalIncome(),
                snapshot.totalExpenditure(),
                snapshot.closingBalance(),
                snapshot.missingEvidenceCount(),
                snapshot.incomeByCategory(),
                snapshot.expenditureByCategory(),
                snapshot.transactions(),
                snapshot.attachments(),
                snapshot.warnings(),
                footnote,
                snapshot.reportedBy(),
                snapshot.signedBy(),
                snapshot.approvedBy()
        );
    }

    // =========================================================
    // TRANSACTION AND EVIDENCE LOADING
    // =========================================================

    private List<TransactionRow> loadTransactionRows(YearMonth period) {
        List<TransactionRow> rows = new ArrayList<>();

        TransactionPageResponse page = transactionService.list(
                period,
                null,
                null,
                null,
                null,
                null,
                null,
                0,
                TRANSACTION_PAGE_SIZE
        );

        rows.addAll(page.items());

        for (int pageIndex = 1; pageIndex < page.totalPages(); pageIndex++) {
            rows.addAll(transactionService.list(
                    period,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    pageIndex,
                    TRANSACTION_PAGE_SIZE
            ).items());
        }

        rows.sort(
                Comparator.comparing(TransactionRow::txDate)
                        .thenComparing(TransactionRow::createdAt)
                        .thenComparing(TransactionRow::id)
        );

        return rows;
    }

    private Map<Long, AttachmentContent> loadEvidence(
            User recorder,
            List<EvidenceReference> references
    ) {
        Map<Long, AttachmentContent> evidence = new LinkedHashMap<>();

        for (EvidenceReference reference : references) {
            try {
                evidence.put(
                        reference.id(),
                        attachmentService.readForReport(
                                recorder,
                                reference.id()
                        )
                );
            } catch (RuntimeException exception) {
                throw new ResponseStatusException(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "Could not include evidence '"
                                + reference.originalFilename()
                                + "'. Check that the private attachment is still available.",
                        exception
                );
            }
        }

        return evidence;
    }

    // =========================================================
    // PDF GENERATION AND STORAGE
    // =========================================================

    private byte[] generateReportPdf(
            User recorder,
            ReportSnapshot snapshot
    ) {
        Map<Long, AttachmentContent> evidence = loadEvidence(
                recorder,
                snapshot.attachments()
        );

        try {
            return reportPdfService.generate(snapshot, evidence);
        } catch (IOException exception) {
            throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "The report PDF could not be generated.",
                    exception
            );
        }
    }

    private String storeReportPdf(
            MonthlyReport report,
            byte[] pdf
    ) {
        String requestedStorageKey = "reports/"
                + report.getReportYear() + "/"
                + String.format("%02d", report.getReportMonth())
                + "/" + UUID.randomUUID() + ".pdf";

        String storedKey;

        try {
            storedKey = fileStorageService.upload(
                    pdf,
                    requestedStorageKey,
                    PDF_MIME_TYPE
            );
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "The report PDF could not be saved to private storage.",
                    exception
            );
        }

        if (storedKey == null || storedKey.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Private storage did not return a valid PDF storage key."
            );
        }

        return storedKey;
    }

    private void deleteUploadedPdf(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return;
        }

        try {
            fileStorageService.delete(storageKey, PDF_MIME_TYPE);
        } catch (RuntimeException cleanupException) {
            // Keep the original operation failure as the primary error.
            // A later storage cleanup process can handle this orphan.
        }
    }

    // =========================================================
    // REPORT DETAILS NORMALIZATION AND SERIALIZATION
    // =========================================================

    private ReportDetails normalizeDetails(ReportDetails details) {
        if (details == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Report details are required."
            );
        }

        return new ReportDetails(
                normalize(details.referenceNumber()),
                details.preparationDate(),
                normalize(details.recipientName()),
                normalize(details.recipientDesignation()),
                normalize(details.postalAddress()),
                normalize(details.telephone()),
                normalize(details.email()),
                normalizeOptionalText(details.website()),
                money(details.actualBankBalance()),
                details.bankBalanceDate()
        );
    }

    private String serializeDetails(ReportDetails details) {
        try {
            return objectMapper.writeValueAsString(details);
        } catch (JacksonException exception) {
            throw new IllegalStateException(
                    "The report details could not be saved.",
                    exception
            );
        }
    }

    private ReportDetails deserializeDetails(String detailsJson) {
        if (detailsJson == null || detailsJson.isBlank()) {
            return null;
        }

        try {
            return objectMapper.readValue(
                    detailsJson,
                    ReportDetails.class
            );
        } catch (JacksonException exception) {
            throw new IllegalStateException(
                    "The saved report details are invalid.",
                    exception
            );
        }
    }

    // =========================================================
    // SNAPSHOT SERIALIZATION
    // =========================================================

    private String serialize(ReportSnapshot snapshot) {
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (JacksonException exception) {
            throw new IllegalStateException(
                    "The final report snapshot could not be saved.",
                    exception
            );
        }
    }

    private ReportSnapshot deserialize(String snapshot) {
        if (snapshot == null || snapshot.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "The finalized report snapshot is missing."
            );
        }

        try {
            return objectMapper.readValue(
                    snapshot,
                    ReportSnapshot.class
            );
        } catch (JacksonException exception) {
            throw new IllegalStateException(
                    "The finalized report snapshot is invalid.",
                    exception
            );
        }
    }

    // =========================================================
    // REPORT VALIDATION
    // =========================================================

    private static void requireDraft(MonthlyReport report) {
        if (report.getStatus() != ReportStatus.DRAFT) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only draft reports can be changed using this operation."
            );
        }
    }

    private static void requireFinalized(MonthlyReport report) {
        if (report.getStatus() != ReportStatus.FINALIZED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only finalized reports can be updated using this operation."
            );
        }

        if (report.getFinalPdfStorageKey() == null
                || report.getFinalPdfStorageKey().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "The finalized report PDF is missing."
            );
        }
    }

    private static void rejectLegacy(MonthlyReport report) {
        if (report.getStatus() == ReportStatus.LEGACY) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This report predates immutable snapshots and has no preserved PDF. "
                            + "It is retained as a read-only legacy record."
            );
        }
    }

    private static String normalizeRequiredFootnote(String footnote) {
        if (footnote == null || footnote.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The report footnote cannot be empty."
            );
        }

        return footnote.trim();
    }

    // =========================================================
    // REPOSITORY AND USER HELPERS
    // =========================================================

    private MonthlyReport findReport(Long id) {
        return reportRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Monthly report not found"
                ));
    }

    private MonthlyReport lockReport(Long id) {
        return reportRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Monthly report not found"
                ));
    }

    private User requireUser(User authenticatedUser) {
        return userRepository.findById(authenticatedUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "The authenticated account is no longer available"
                ));
    }

    // =========================================================
    // GENERAL VALUE HELPERS
    // =========================================================

    private static YearMonth period(int year, int month) {
        try {
            return YearMonth.of(year, month);
        } catch (DateTimeException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The report year or month is invalid.",
                    exception
            );
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }

    private static String normalizeOptionalText(String value) {
        return value == null || value.isBlank()
                ? null
                : value.trim();
    }

    private static BigDecimal money(BigDecimal value) {
        return value == null
                ? ZERO
                : value.setScale(2, RoundingMode.UNNECESSARY);
    }

    private static List<CategoryAmount> categoryAmounts(
            Map<String, BigDecimal> totals
    ) {
        return totals.entrySet().stream()
                .map(entry -> new CategoryAmount(
                        entry.getKey(),
                        money(entry.getValue())
                ))
                .toList();
    }

    public record ReportDownload(
            byte[] contents,
            String filename,
            Long reportId
    ) {}
}
