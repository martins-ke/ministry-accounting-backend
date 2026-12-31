package com.stackteck.ministry.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stackteck.ministry.dashboard.DashboardDtos.Chart;
import com.stackteck.ministry.dashboard.DashboardDtos.DashboardSummary;
import com.stackteck.ministry.dashboard.DashboardDtos.Kpis;
import com.stackteck.ministry.dashboard.DashboardDtos.MonthlyAggregate;
import com.stackteck.ministry.dashboard.DashboardDtos.RecentTransactions;
import com.stackteck.ministry.transaction.TransactionDtos.TransactionSummary;
import com.stackteck.ministry.transaction.TransactionService;

@Service
public class DashboardService {

    private static final int RECENT_TRANSACTION_LIMIT = 5;
    private static final int CHART_MONTH_WINDOW = 12;

    private final TransactionService transactionService;
    private final DashboardRepository dashboardRepository;

    public DashboardService(
            TransactionService transactionService,
            DashboardRepository dashboardRepository
    ) {
        this.transactionService = transactionService;
        this.dashboardRepository = dashboardRepository;
    }

    @Transactional(readOnly = true)
    public DashboardSummary summary() {

        TransactionSummary summary = transactionService.currentSummary();

        List<RecentTransactions> recentTx =
                dashboardRepository.findRecentTransactions(
                        PageRequest.of(0, RECENT_TRANSACTION_LIMIT)
                );

        Chart chart = buildChart();

        return new DashboardSummary(
                new Kpis(
                        summary.periodIncome(),
                        summary.periodExpenditure(),
                        summary.closingBalance()
                ),
                recentTx,
                chart
        );
    }

    private Chart buildChart() {

        LocalDate fromDate = LocalDate.now()
                .minusMonths(CHART_MONTH_WINDOW - 1)
                .withDayOfMonth(1);

        List<MonthlyAggregate> aggregates =
                dashboardRepository.findMonthlyAggregates(fromDate); 

        List<Integer> months = new ArrayList<>(aggregates.size());
        List<BigDecimal> income = new ArrayList<>(aggregates.size());
        List<BigDecimal> expenditure = new ArrayList<>(aggregates.size());

        BigDecimal max = BigDecimal.ZERO;

        for (MonthlyAggregate aggregate : aggregates) {

            months.add(aggregate.month());

            BigDecimal monthIncome = aggregate.income() == null
                    ? BigDecimal.ZERO
                    : aggregate.income();

            BigDecimal monthExpenditure = aggregate.expenditure() == null
                    ? BigDecimal.ZERO
                    : aggregate.expenditure();

            income.add(monthIncome);
            expenditure.add(monthExpenditure);

            BigDecimal rowMax = monthIncome.max(monthExpenditure);
            if (rowMax.compareTo(max) > 0) {
                max = rowMax;
            }
        }

        return new Chart(months, max, income, expenditure);
    }
}