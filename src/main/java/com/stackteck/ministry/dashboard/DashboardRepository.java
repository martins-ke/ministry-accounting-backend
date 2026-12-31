package com.stackteck.ministry.dashboard;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.stackteck.ministry.dashboard.DashboardDtos.MonthlyAggregate;
import com.stackteck.ministry.dashboard.DashboardDtos.RecentTransactions;
import com.stackteck.ministry.transaction.Transaction;

public interface DashboardRepository extends Repository<Transaction, Long> {

    @Query("""
            SELECT new com.stackteck.ministry.dashboard.DashboardDtos$RecentTransactions(
                t.id, t.txDate, t.description, t.amount
            )
            FROM Transaction t
            WHERE t.deletedAt IS NULL
            ORDER BY t.txDate DESC, t.id DESC
            """)
    List<RecentTransactions> findRecentTransactions(Pageable pageable);

    @Query("""
            SELECT new com.stackteck.ministry.dashboard.DashboardDtos$MonthlyAggregate(
                MONTH(t.txDate),
                COALESCE(SUM(CASE WHEN t.type = com.stackteck.ministry.transaction.TransactionType.INCOME
                                  THEN t.amount ELSE 0 END), 0),
                COALESCE(SUM(CASE WHEN t.type = com.stackteck.ministry.transaction.TransactionType.EXPENDITURE
                                  THEN t.amount ELSE 0 END), 0)
            )
            FROM Transaction t
            WHERE t.deletedAt IS NULL
              AND t.txDate >= :fromDate
            GROUP BY YEAR(t.txDate), MONTH(t.txDate)
            ORDER BY YEAR(t.txDate), MONTH(t.txDate)
            """)
    List<MonthlyAggregate> findMonthlyAggregates(@Param("fromDate") LocalDate fromDate);
}