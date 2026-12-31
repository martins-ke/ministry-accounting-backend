package com.stackteck.ministry.transaction;

import com.stackteck.ministry.transaction.TransactionDtos.AttachmentSummary;
import com.stackteck.ministry.transaction.TransactionDtos.TransactionRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

public interface TransactionRepositoryCustom {

    List<TransactionRow> findRows(Search search, long offset, int size);

    long countRows(Search search);

    PeriodTotals summarize(LocalDate from, LocalDate to);

    BigDecimal runningBalanceAt(Transaction transaction);

    List<String> findCategories(String query);

    List<AttachmentSummary> findConfirmedAttachments(Long transactionId);

    record Search(
            YearMonth month,
            LocalDate from,
            LocalDate to,
            TransactionType type,
            String category,
            Boolean missingEvidence,
            String query
    ) {}

    record PeriodTotals(
            BigDecimal openingBalance,
            BigDecimal periodIncome,
            BigDecimal periodExpenditure
    ) {}
}
