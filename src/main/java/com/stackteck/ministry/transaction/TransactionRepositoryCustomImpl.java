package com.stackteck.ministry.transaction;

import com.stackteck.ministry.transaction.TransactionDtos.AttachmentSummary;
import com.stackteck.ministry.transaction.TransactionDtos.TransactionRow;
import com.stackteck.ministry.transaction.TransactionDtos.UserRef;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
class TransactionRepositoryCustomImpl implements TransactionRepositoryCustom {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public List<TransactionRow> findRows(Search search, long offset, int size) {
        StringBuilder sql = new StringBuilder("""
                WITH ledger AS (
                    SELECT t.id, t.tx_date, t.description, t.type, t.amount,
                           t.category, t.reference_no, t.recorded_by,
                           t.created_at, t.updated_at,
                           SUM(CASE WHEN t.type = 'INCOME'
                                    THEN t.amount ELSE -t.amount END)
                               OVER (ORDER BY t.tx_date, t.created_at, t.id
                                     ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW)
                               AS running_balance,
                           (SELECT COUNT(*)
                              FROM attachments a
                             WHERE a.transaction_id = t.id
                               AND a.deleted_at IS NULL
                               AND a.status = 'CONFIRMED') AS attachment_count
                      FROM transactions t
                     WHERE t.deleted_at IS NULL
                )
                SELECT l.id, l.tx_date, l.description, l.type, l.amount,
                       l.category, l.reference_no, l.running_balance,
                       l.attachment_count,
                       CASE WHEN l.attachment_count = 0 THEN TRUE ELSE FALSE END,
                       u.id, u.username, u.full_name, l.created_at, l.updated_at
                  FROM ledger l
                  JOIN users u ON u.id = l.recorded_by
                 WHERE 1 = 1
                """);
        Map<String, Object> parameters = new HashMap<>();
        appendLedgerFilters(sql, parameters, search);
        sql.append("""
                 ORDER BY l.tx_date DESC, l.created_at DESC, l.id DESC
                 LIMIT :limit OFFSET :offset
                """);

        Query query = entityManager.createNativeQuery(sql.toString());
        parameters.forEach(query::setParameter);
        query.setParameter("limit", size);
        query.setParameter("offset", offset);

        List<?> results = query.getResultList();
        List<TransactionRow> rows = new ArrayList<>(results.size());
        for (Object result : results) {
            Object[] row = (Object[]) result;
            rows.add(new TransactionRow(
                    number(row[0]).longValue(),
                    localDate(row[1]),
                    (String) row[2],
                    TransactionType.valueOf((String) row[3]),
                    (BigDecimal) row[4],
                    (String) row[5],
                    (String) row[6],
                    (BigDecimal) row[7],
                    number(row[8]).intValue(),
                    booleanValue(row[9]),
                    new UserRef(number(row[10]).longValue(), (String) row[11], (String) row[12]),
                    localDateTime(row[13]),
                    localDateTime(row[14])
            ));
        }
        return rows;
    }

    @Override
    public long countRows(Search search) {
        StringBuilder sql = new StringBuilder("""
                SELECT COUNT(*)
                  FROM transactions t
                 WHERE t.deleted_at IS NULL
                """);
        Map<String, Object> parameters = new HashMap<>();
        appendTransactionFilters(sql, parameters, search);
        Query query = entityManager.createNativeQuery(sql.toString());
        parameters.forEach(query::setParameter);
        return number(query.getSingleResult()).longValue();
    }

    @Override
    public PeriodTotals summarize(LocalDate from, LocalDate to) {
        StringBuilder sql = new StringBuilder("SELECT ");
        Map<String, Object> parameters = new HashMap<>();

        if (from == null) {
            sql.append("CAST(0 AS DECIMAL(15, 2))");
        } else {
            sql.append("""
                    COALESCE(SUM(CASE WHEN t.tx_date < :openingDate
                        THEN CASE WHEN t.type = 'INCOME' THEN t.amount ELSE -t.amount END
                        ELSE 0 END), 0)
                    """);
            parameters.put("openingDate", from);
        }

        sql.append("""
                , COALESCE(SUM(CASE WHEN t.type = 'INCOME'
                """);
        appendDateFilter(sql, parameters, from, to, "t");
        sql.append(" THEN t.amount ELSE 0 END), 0)");
        sql.append("""
                , COALESCE(SUM(CASE WHEN t.type = 'EXPENDITURE'
                """);
        appendDateFilter(sql, parameters, from, to, "t");
        sql.append(" THEN t.amount ELSE 0 END), 0)");
        sql.append(" FROM transactions t WHERE t.deleted_at IS NULL");

        Query query = entityManager.createNativeQuery(sql.toString());
        parameters.forEach(query::setParameter);
        Object[] totals = (Object[]) query.getSingleResult();
        return new PeriodTotals(
                (BigDecimal) totals[0],
                (BigDecimal) totals[1],
                (BigDecimal) totals[2]
        );
    }

    @Override
    public BigDecimal runningBalanceAt(Transaction transaction) {
        Object result = entityManager.createNativeQuery("""
                SELECT COALESCE(SUM(
                    CASE WHEN t.type = 'INCOME' THEN t.amount ELSE -t.amount END
                ), 0)
                  FROM transactions t
                 WHERE t.deleted_at IS NULL
                   AND (
                        t.tx_date < :txDate
                        OR (t.tx_date = :txDate AND t.created_at < :createdAt)
                        OR (t.tx_date = :txDate AND t.created_at = :createdAt AND t.id <= :id)
                   )
                """)
                .setParameter("txDate", transaction.getTxDate())
                .setParameter("createdAt", transaction.getCreatedAt())
                .setParameter("id", transaction.getId())
                .getSingleResult();
        return (BigDecimal) result;
    }

    @Override
    public List<String> findCategories(String queryText) {
        StringBuilder sql = new StringBuilder("""
                SELECT t.category
                  FROM transactions t
                 WHERE t.deleted_at IS NULL
                   AND t.category IS NOT NULL
                   AND TRIM(t.category) <> ''
                """);
        Map<String, Object> parameters = new HashMap<>();
        if (queryText != null && !queryText.isBlank()) {
            sql.append(" AND LOWER(t.category) LIKE :categoryQuery");
            parameters.put("categoryQuery", "%" + queryText.trim().toLowerCase() + "%");
        }
        sql.append(" GROUP BY t.category ORDER BY LOWER(t.category)");
        Query query = entityManager.createNativeQuery(sql.toString());
        parameters.forEach(query::setParameter);
        List<?> results = query.getResultList();
        return results.stream().map(String.class::cast).toList();
    }

    @Override
    public List<AttachmentSummary> findConfirmedAttachments(Long transactionId) {
        List<?> results = entityManager.createNativeQuery("""
                SELECT a.id, a.transaction_id, a.storage_key, a.original_filename,
                       a.mime_type, a.file_size_bytes, a.caption, u.id, u.username,
                       u.full_name, a.uploaded_at
                  FROM attachments a
                  JOIN users u ON u.id = a.uploaded_by
                 WHERE a.transaction_id = :transactionId
                   AND a.deleted_at IS NULL
                   AND a.status = 'CONFIRMED'
                 ORDER BY a.uploaded_at, a.id
                """)
                .setParameter("transactionId", transactionId)
                .getResultList();
        List<AttachmentSummary> attachments = new ArrayList<>(results.size());
        for (Object result : results) {
            Object[] row = (Object[]) result;
            attachments.add(new AttachmentSummary(
                    number(row[0]).longValue(),
                    number(row[1]).longValue(),
                    (String) row[2],
                    (String) row[3],
                    (String) row[4],
                    number(row[5]).longValue(),
                    (String) row[6],
                    new UserRef(number(row[7]).longValue(), (String) row[8], (String) row[9]),
                    localDateTime(row[10])
            ));
        }
        return attachments;
    }

    private void appendLedgerFilters(
            StringBuilder sql,
            Map<String, Object> parameters,
            Search search
    ) {
        appendMonthFilter(sql, parameters, search.month(), "l");
        appendDateFilter(sql, parameters, search.from(), search.to(), "l");
        if (search.type() != null) {
            sql.append(" AND l.type = :type");
            parameters.put("type", search.type().name());
        }
        if (search.category() != null && !search.category().isBlank()) {
            sql.append(" AND l.category = :category");
            parameters.put("category", search.category().trim());
        }
        if (search.missingEvidence() != null) {
            sql.append(search.missingEvidence()
                    ? " AND l.attachment_count = 0"
                    : " AND l.attachment_count > 0");
        }
        appendSearchFilter(sql, parameters, search, "l");
    }

    private void appendTransactionFilters(
            StringBuilder sql,
            Map<String, Object> parameters,
            Search search
    ) {
        appendMonthFilter(sql, parameters, search.month(), "t");
        appendDateFilter(sql, parameters, search.from(), search.to(), "t");
        if (search.type() != null) {
            sql.append(" AND t.type = :type");
            parameters.put("type", search.type().name());
        }
        if (search.category() != null && !search.category().isBlank()) {
            sql.append(" AND t.category = :category");
            parameters.put("category", search.category().trim());
        }
        if (search.missingEvidence() != null) {
            sql.append(search.missingEvidence()
                    ? """
                       AND NOT EXISTS (
                           SELECT 1 FROM attachments a
                            WHERE a.transaction_id = t.id
                              AND a.deleted_at IS NULL AND a.status = 'CONFIRMED'
                       )
                       """
                    : """
                       AND EXISTS (
                           SELECT 1 FROM attachments a
                            WHERE a.transaction_id = t.id
                              AND a.deleted_at IS NULL AND a.status = 'CONFIRMED'
                       )
                       """);
        }
        appendSearchFilter(sql, parameters, search, "t");
    }

    private void appendSearchFilter(
            StringBuilder sql,
            Map<String, Object> parameters,
            Search search,
            String alias
    ) {
        if (search.query() != null && !search.query().isBlank()) {
            sql.append(" AND (LOWER(").append(alias)
                    .append(".description) LIKE :searchText")
                    .append(" OR LOWER(COALESCE(").append(alias)
                    .append(".category, '')) LIKE :searchText")
                    .append(" OR LOWER(").append(alias)
                    .append(".type) LIKE :searchText")
                    .append(" OR CAST(").append(alias)
                    .append(".amount AS CHAR(32)) LIKE :searchText")
                    .append(" OR CAST(").append(alias)
                    .append(".tx_date AS CHAR(32)) LIKE :searchText")
                    .append(" OR LOWER(COALESCE(").append(alias)
                    .append(".reference_no, '')) LIKE :searchText")
                    .append(" OR EXISTS (SELECT 1 FROM users search_user WHERE search_user.id = ")
                    .append(alias).append(".recorded_by AND (LOWER(search_user.username) LIKE :searchText")
                    .append(" OR LOWER(search_user.full_name) LIKE :searchText)))");
            parameters.put("searchText", "%" + search.query().trim().toLowerCase() + "%");
        }
    }

    private void appendDateFilter(
            StringBuilder sql,
            Map<String, Object> parameters,
            LocalDate from,
            LocalDate to,
            String alias
    ) {
        if (from != null) {
            sql.append(" AND ").append(alias).append(".tx_date >= :fromDate ");
            parameters.put("fromDate", from);
        }
        if (to != null) {
            sql.append(" AND ").append(alias).append(".tx_date <= :toDate ");
            parameters.put("toDate", to);
        }
    }

    private void appendMonthFilter(StringBuilder sql, Map<String, Object> parameters, YearMonth month, String alias
 ) {
        if (month == null) {
            return;
        }
        sql.append(" AND ").append(alias).append(".tx_date >= :monthStart")
                .append(" AND ").append(alias).append(".tx_date < :monthEnd");
        parameters.put("monthStart", month.atDay(1));
        parameters.put("monthEnd", month.plusMonths(1).atDay(1));
    }

    private static Number number(Object value) {
        return (Number) value;
    }

    private static boolean booleanValue(Object value) {
        if (value instanceof Boolean result) {
            return result;
        }
        return number(value).intValue() != 0;
    }

    private static LocalDate localDate(Object value) {
        if (value instanceof LocalDate date) {
            return date;
        }
        return ((Date) value).toLocalDate();
    }

    private static LocalDateTime localDateTime(Object value) {
        if (value instanceof LocalDateTime dateTime) {
            return dateTime;
        }
        return ((Timestamp) value).toLocalDateTime();
    }
}
