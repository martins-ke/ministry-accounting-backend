package com.stackteck.ministry.report;

import com.stackteck.ministry.transaction.TransactionType;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class ReportDtos {

    private ReportDtos() {}

    public record GenerateReportRequest(
            @NotNull @Min(2000) @Max(2100) Integer year,
            @NotNull @Min(1) @Max(12) Integer month,
            @Size(max = 5000) String notes
    ) {}

    public record ReportDetails(
            @NotBlank
            @Size(max = 120)
            String referenceNumber,

            @NotNull
            LocalDate preparationDate,

            @NotBlank
            @Size(max = 150)
            String recipientName,

            @NotBlank
            @Size(max = 150)
            String recipientDesignation,

            @NotBlank
            @Size(max = 255)
            String postalAddress,

            @NotBlank
            @Size(max = 30)
            String telephone,

            @NotBlank
            @Email
            @Size(max = 150)
            String email,

            @Size(max = 255)
            String website,

            @NotNull
            @Digits(integer = 13, fraction = 2)
            BigDecimal actualBankBalance,

            @NotNull
            LocalDate bankBalanceDate
    ) {}

    public record UpdateReportDetailsRequest(
            @NotNull
            @Valid
            ReportDetails reportDetails
    ) {}

    public record UpdateReportNotesRequest(
            @Size(max = 5000) String notes
    ) {}

    public record UpdateReportRequest(
            @Size(max = 5000) String footnote,

            @NotNull
            @Valid
            ReportDetails reportDetails
    ) {}

    public record FinalizeReportRequest(
            @NotBlank
            @Size(max = 120)
            String reportedBy,

            @Size(max = 120)
            String signedBy,

            @Size(max = 120)
            String approvedBy
    ) {}

    public record CategoryAmount(
            String category,
            BigDecimal amount
    ) {}

    public record EvidenceReference(
            Long id,
            Long transactionId,
            String transactionDescription,
            String transactionReference,
            String txDate,
            String mimeType,
            String originalFilename,
            String caption,
            String uploadedAt
    ) {}

    public record ReportTransaction(
            Long id,
            String txDate,
            String referenceNo,
            String description,
            String category,
            TransactionType type,
            BigDecimal amount,
            boolean evidenceAvailable,
            List<EvidenceReference> evidence
    ) {}

    public record ReportSnapshot(
            int year,
            int month,
            String ministryName,
            String currency,
            String generatedAt,
            ReportDetails reportDetails,
            BigDecimal openingBalance,
            BigDecimal totalIncome,
            BigDecimal totalExpenditure,
            BigDecimal closingBalance,
            int missingEvidenceCount,
            List<CategoryAmount> incomeByCategory,
            List<CategoryAmount> expenditureByCategory,
            List<ReportTransaction> transactions,
            List<EvidenceReference> attachments,
            List<String> warnings,
            String notes,
            String reportedBy,
            String signedBy,
            String approvedBy
    ) {}

    public record MonthlyReportResponse(
            Long id,
            int year,
            int month,
            ReportStatus status,
            String ministryName,
            String currency,
            String generatedAt,
            ReportDetails reportDetails,
            BigDecimal openingBalance,
            BigDecimal totalIncome,
            BigDecimal totalExpenditure,
            BigDecimal closingBalance,
            int missingEvidenceCount,
            List<CategoryAmount> incomeByCategory,
            List<CategoryAmount> expenditureByCategory,
            List<ReportTransaction> transactions,
            List<EvidenceReference> attachments,
            List<String> warnings,
            String notes,
            String reportedBy,
            String signedBy,
            String approvedBy,
            String exportedAt,
            String finalizedAt,
            String finalizedBy,
            boolean pdfAvailable
    ) {}

    public record MonthlyReportListItem(
            Long id,
            int year,
            int month,
            ReportStatus status,
            String exportedAt,
            String finalizedAt,
            boolean pdfAvailable
    ) {}

    public record MonthlyReportList(
            List<MonthlyReportListItem> reports
    ) {}
}