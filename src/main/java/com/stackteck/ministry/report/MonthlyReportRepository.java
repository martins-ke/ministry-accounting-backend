package com.stackteck.ministry.report;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MonthlyReportRepository extends JpaRepository<MonthlyReport, Long> {

    Optional<MonthlyReport> findByReportYearAndReportMonth(int reportYear, int reportMonth);

    List<MonthlyReport> findAllByOrderByReportYearDescReportMonthDesc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT report FROM MonthlyReport report WHERE report.id = :id")
    Optional<MonthlyReport> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT report FROM MonthlyReport report
             WHERE report.reportYear = :year AND report.reportMonth = :month
            """)
    Optional<MonthlyReport> findByPeriodForUpdate(
            @Param("year") int year,
            @Param("month") int month
    );
}
