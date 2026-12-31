package com.stackteck.ministry.transaction;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class TransactionDtos {

    private TransactionDtos() {}

    public record CreateTransactionRequest(
            @NotNull LocalDate txDate,
            @NotBlank @Size(max = 500) String description,
            @NotNull TransactionType type,
            @NotNull
            @DecimalMin(value = "0.00", inclusive = false)
            @Digits(integer = 13, fraction = 2)
            BigDecimal amount,
            @Size(max = 100) String category,
            @Size(max = 100) String referenceNo
    ) {}

    public record UpdateTransactionRequest(
            @NotNull LocalDate txDate,
            @NotBlank @Size(max = 500) String description,
            @NotNull TransactionType type,
            @NotNull
            @DecimalMin(value = "0.00", inclusive = false)
            @Digits(integer = 13, fraction = 2)
            BigDecimal amount,
            @Size(max = 100) String category,
            @Size(max = 100) String referenceNo
    ) {}

    public record UserRef(Long id, String username, String fullName) {}

    public record AttachmentSummary(
            Long id,
            Long transactionId,
            String storageKey,
            String originalFilename,
            String mimeType,
            long fileSizeBytes,
            String caption,
            UserRef uploadedBy,
            LocalDateTime uploadedAt
    ) {}

    public record TransactionRow(
            Long id,
            LocalDate txDate,
            String description,
            TransactionType type,
            BigDecimal amount,
            String category,
            String referenceNo,
            BigDecimal runningBalance,
            int attachmentCount,
            boolean missingEvidence,
            UserRef recordedBy,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {}

    public record TransactionDetail(
            Long id,
            LocalDate txDate,
            String description,
            TransactionType type,
            BigDecimal amount,
            String category,
            String referenceNo,
            BigDecimal runningBalance,
            int attachmentCount,
            boolean missingEvidence,
            UserRef recordedBy,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            List<AttachmentSummary> attachments
    ) {}

    public record TransactionPageResponse(
            List<TransactionRow> items,
            int page,
            int size,
            long totalElements,
            int totalPages,
            BigDecimal openingBalance,
            BigDecimal periodIncome,
            BigDecimal periodExpenditure,
            BigDecimal closingBalance
    ) {}

    public record TransactionSummary(
            BigDecimal openingBalance,
            BigDecimal periodIncome,
            BigDecimal periodExpenditure,
            BigDecimal closingBalance
    ) {}
}
