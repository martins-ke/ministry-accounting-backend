package com.stackteck.ministry.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class DashboardDtos {

    private DashboardDtos() {}

    public record DashboardSummary(
            Kpis kpis,
            List<RecentTransactions> recentTransactions,
            Chart chart
    ) {}
    
    public record Kpis(
    		BigDecimal totalIncome,
            BigDecimal totalExpenditure,
            BigDecimal currentBalance
    ) {}
    
    public record RecentTransactions(
    		Long id,
    		LocalDate date,
    		String description,
    		BigDecimal amount
    ) {}
    
    public record Chart(
    		List<Integer> months, 
    		BigDecimal max,
    		List<BigDecimal> income,
    		List<BigDecimal> expenditure
    ) {}
    
    public record MonthlyAggregate(
            Integer month,
            BigDecimal income,
            BigDecimal expenditure
    ) {}
}
