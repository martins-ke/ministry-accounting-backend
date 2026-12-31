package com.stackteck.ministry.transaction;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.stackteck.ministry.dashboard.DashboardDtos.RecentTransactions;

public interface TransactionRepository
        extends JpaRepository<Transaction, Long>, TransactionRepositoryCustom {

    Optional<Transaction> findByIdAndDeletedAtIsNull(Long id);
    
    @Query("SELECT s.id, s.txDate, s.description, s.category, s.amount FROM Transaction s ORDER BY s.txDate DESC LIMIT 5")
	List<RecentTransactions> recentTransactions();
}
