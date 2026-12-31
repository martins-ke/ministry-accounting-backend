package com.stackteck.ministry.transaction;

import com.stackteck.ministry.audit.AuditLogService;
import com.stackteck.ministry.auth.User;
import com.stackteck.ministry.auth.UserRepository;
import com.stackteck.ministry.transaction.TransactionDtos.AttachmentSummary;
import com.stackteck.ministry.transaction.TransactionDtos.CreateTransactionRequest;
import com.stackteck.ministry.transaction.TransactionDtos.TransactionDetail;
import com.stackteck.ministry.transaction.TransactionDtos.TransactionPageResponse;
import com.stackteck.ministry.transaction.TransactionDtos.TransactionRow;
import com.stackteck.ministry.transaction.TransactionDtos.TransactionSummary;
import com.stackteck.ministry.transaction.TransactionDtos.UpdateTransactionRequest;
import com.stackteck.ministry.transaction.TransactionDtos.UserRef;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TransactionService {

    private static final String AUDIT_ENTITY = "TRANSACTION";
    private final TransactionRepository transactionRepository;
    private final UserRepository userRepository;
    private final AuditLogService auditLogService;

    public TransactionService(
            TransactionRepository transactionRepository,
            UserRepository userRepository,
            AuditLogService auditLogService
    ) {
        this.transactionRepository = transactionRepository;
        this.userRepository = userRepository;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public TransactionDetail create(
            User authenticatedUser,
            CreateTransactionRequest request,
            String ipAddress
    ) {
        User recorder = requireUser(authenticatedUser);
        Transaction transaction = new Transaction(
                request.txDate(),
                request.description().trim(),
                request.type(),
                request.amount(),
                normalizeOptional(request.category()),
                normalizeOptional(request.referenceNo()),
                recorder
        );
        transactionRepository.saveAndFlush(transaction);
        auditLogService.record(
                recorder,
                "TRANSACTION_CREATED",
                AUDIT_ENTITY,
                transaction.getId(),
                Map.of("after", snapshot(transaction)),
                ipAddress
        );
        return toDetail(transaction);
    }

    @Transactional(readOnly = true)
    public TransactionPageResponse list(
            YearMonth month,
            LocalDate from,
            LocalDate to,
            TransactionType type,
            String category,
            Boolean missingEvidence,
            String query,
            int page,
            int size
    ) {
        validateRange(from, to);
        TransactionRepositoryCustom.Search search = new TransactionRepositoryCustom.Search(
                month,
                from,
                to,
                type,
                normalizeOptional(category),
                missingEvidence,
                normalizeOptional(query)
        );
        long offset = (long) page * size;
        List<TransactionRow> rows = transactionRepository.findRows(search, offset, size);
        long totalElements = transactionRepository.countRows(search);
        int totalPages = Math.toIntExact(
                totalElements / size + (totalElements % size == 0 ? 0 : 1)
        );
        LocalDate summaryFrom = month == null ? from : month.atDay(1);
        LocalDate summaryTo = month == null ? to : month.atEndOfMonth();
        TransactionSummary summary = summarize(summaryFrom, summaryTo);

        return new TransactionPageResponse(
                rows,
                page,
                size,
                totalElements,
                totalPages,
                summary.openingBalance(),
                summary.periodIncome(),
                summary.periodExpenditure(),
                summary.closingBalance()
        );
    }

    @Transactional(readOnly = true)
    public TransactionSummary currentSummary() {
        return summarize(null, null);
    }

    @Transactional(readOnly = true)
    public TransactionDetail get(Long id) {
        return toDetail(findActive(id));
    }

    @Transactional
    public TransactionDetail update(
            User authenticatedUser,
            Long id,
            UpdateTransactionRequest request,
            String ipAddress
    ) {
        User recorder = requireUser(authenticatedUser);
        Transaction transaction = findActive(id);
        Map<String, Object> before = snapshot(transaction);
        transaction.update(
                request.txDate(),
                request.description().trim(),
                request.type(),
                request.amount(),
                normalizeOptional(request.category()),
                normalizeOptional(request.referenceNo())
        );
        transactionRepository.flush();
        auditLogService.record(
                recorder,
                "TRANSACTION_UPDATED",
                AUDIT_ENTITY,
                transaction.getId(),
                Map.of("before", before, "after", snapshot(transaction)),
                ipAddress
        );
        return toDetail(transaction);
    }

    @Transactional
    public void delete(User authenticatedUser, Long id, String ipAddress) {
        User recorder = requireUser(authenticatedUser);
        Transaction transaction = findActive(id);
        Map<String, Object> before = snapshot(transaction);
        transaction.softDelete();
        transactionRepository.flush();
        Map<String, Object> after = snapshot(transaction);
        after.put("deletedAt", transaction.getDeletedAt().toString());
        auditLogService.record(
                recorder,
                "TRANSACTION_SOFT_DELETED",
                AUDIT_ENTITY,
                transaction.getId(),
                Map.of("before", before, "after", after),
                ipAddress
        );
    }

    @Transactional(readOnly = true)
    public List<String> categories(String query) {
        return transactionRepository.findCategories(normalizeOptional(query));
    }

    private TransactionDetail toDetail(Transaction transaction) {
        List<AttachmentSummary> attachments =
                transactionRepository.findConfirmedAttachments(transaction.getId());
        return new TransactionDetail(
                transaction.getId(),
                transaction.getTxDate(),
                transaction.getDescription(),
                transaction.getType(),
                transaction.getAmount(),
                transaction.getCategory(),
                transaction.getReferenceNo(),
                transactionRepository.runningBalanceAt(transaction),
                attachments.size(),
                attachments.isEmpty(),
                toUserRef(transaction.getRecordedBy()),
                transaction.getCreatedAt(),
                transaction.getUpdatedAt(),
                attachments
        );
    }

    private Transaction findActive(Long id) {
        return transactionRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Transaction not found"
                ));
    }

    private TransactionSummary summarize(LocalDate from, LocalDate to) {
        TransactionRepositoryCustom.PeriodTotals totals =
                transactionRepository.summarize(from, to);
        BigDecimal openingBalance = money(totals.openingBalance());
        BigDecimal periodIncome = money(totals.periodIncome());
        BigDecimal periodExpenditure = money(totals.periodExpenditure());
        BigDecimal closingBalance = openingBalance
                .add(periodIncome)
                .subtract(periodExpenditure);
        return new TransactionSummary(
                openingBalance,
                periodIncome,
                periodExpenditure,
                money(closingBalance)
        );
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }

    private User requireUser(User authenticatedUser) {
        return userRepository.findById(authenticatedUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "The authenticated account is no longer available"
                ));
    }

    private UserRef toUserRef(User user) {
        return new UserRef(user.getId(), user.getUsername(), user.getFullName());
    }

    private Map<String, Object> snapshot(Transaction transaction) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("txDate", transaction.getTxDate().toString());
        details.put("description", transaction.getDescription());
        details.put("type", transaction.getType().name());
        details.put("amount", transaction.getAmount().toPlainString());
        details.put("category", transaction.getCategory());
        details.put("referenceNo", transaction.getReferenceNo());
        details.put("recordedBy", transaction.getRecordedBy().getId());
        return details;
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static void validateRange(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "'from' date must be on or before 'to' date"
            );
        }
    }
}
