package com.stackteck.ministry.auth;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface RefreshTokenRepository
        extends JpaRepository<RefreshToken, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT r
            FROM RefreshToken r
            WHERE r.tokenHash = :tokenHash
            AND r.revokedAt IS NULL
            """)
    Optional<RefreshToken> findByTokenHashAndRevokedAtIsNull(
            @Param("tokenHash") String tokenHash
    );

    @org.springframework.data.jpa.repository.Modifying
    @Query("""
            UPDATE RefreshToken r
            SET r.revokedAt = :now
            WHERE r.user.id = :userId
            AND r.revokedAt IS NULL
            """)
    void revokeAllForUser(
            @Param("userId") Long userId,
            @Param("now") java.time.LocalDateTime now
    );
}