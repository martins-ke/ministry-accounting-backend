package com.stackteck.ministry.attachment;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    Optional<Attachment> findByIdAndDeletedAtIsNull(Long id);

    Page<Attachment> findByTransactionIsNullAndDeletedAtIsNullAndStatusOrderByUploadedAtDescIdDesc(
            AttachmentStatus status,
            Pageable pageable
    );

    long countByTransactionIsNullAndDeletedAtIsNullAndStatus(AttachmentStatus status);

    @Query("""
            SELECT a
              FROM Attachment a
              LEFT JOIN a.transaction t
             WHERE a.deletedAt IS NULL
               AND a.status = :status
               AND (
                    (t.id IS NOT NULL AND t.deletedAt IS NULL AND t.txDate BETWEEN :from AND :to)
                    OR (t.id IS NULL AND a.uploadedAt >= :uploadedFrom AND a.uploadedAt < :uploadedTo)
               )
             ORDER BY a.uploadedAt, a.id
            """)
    List<Attachment> findForMonthlyReport(
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("uploadedFrom") LocalDateTime uploadedFrom,
            @Param("uploadedTo") LocalDateTime uploadedTo,
            @Param("status") AttachmentStatus status
    );
}
