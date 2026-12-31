
package com.stackteck.ministry.auth;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AccountSetupStateRepository
        extends JpaRepository<AccountSetupState, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s
            FROM AccountSetupState s
            WHERE s.id = :id
            """)
    Optional<AccountSetupState> findByIdForUpdate(
            @Param("id") Long id
    );
}
