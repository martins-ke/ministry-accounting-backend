
package com.stackteck.ministry.report;

import com.stackteck.ministry.auth.User;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Entity
@Table(
        name = "monthly_reports",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_monthly_reports_period",
                columnNames = {"report_year", "report_month"}
        )
)
public class MonthlyReport {

    private static final ZoneId REPORT_ZONE =
            ZoneId.of("Africa/Nairobi");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "report_year", nullable = false)
    private int reportYear;

    @Column(name = "report_month", nullable = false)
    private int reportMonth;

    @Column(name = "summary_notes", columnDefinition = "TEXT")
    private String summaryNotes;

    @Column(name = "report_details_json", columnDefinition = "LONGTEXT")
    private String reportDetailsJson;

    @Column(name = "reported_by", nullable = false, length = 120)
    private String reportedBy = "";

    @Column(name = "signed_by", nullable = false, length = 120)
    private String signedBy = "";

    @Column(name = "approved_by", nullable = false, length = 120)
    private String approvedBy = "";

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "exported_by", nullable = false)
    private User exportedBy;

    @Column(name = "exported_at", nullable = false, updatable = false)
    private LocalDateTime exportedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "report_status", nullable = false, length = 16)
    private ReportStatus status;

    @Column(name = "snapshot_json", columnDefinition = "LONGTEXT")
    private String snapshotJson;

    @Column(name = "final_pdf_storage_key", length = 255)
    private String finalPdfStorageKey;

    @Column(name = "finalized_at")
    private LocalDateTime finalizedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "finalized_by")
    private User finalizedBy;

    protected MonthlyReport() {}

    MonthlyReport(int year, int month, User createdBy) {
        this.reportYear = year;
        this.reportMonth = month;
        this.exportedBy = createdBy;
        this.status = ReportStatus.DRAFT;
    }

    @PrePersist
    void setExportedAt() {
        if (exportedAt == null) {
            exportedAt = LocalDateTime.now(REPORT_ZONE);
        }
    }

    void updateNotes(String notes) {
        requireDraft();
        this.summaryNotes = normalizeNotes(notes);
    }

    void updateReportDetails(String detailsJson) {
        requireDraft();

        if (detailsJson == null || detailsJson.isBlank()) {
            throw new IllegalArgumentException(
                    "Report details cannot be empty."
            );
        }

        this.reportDetailsJson = detailsJson;
    }

    /**
     * Updates the complete content of a finalized report.
     * Its finalized status and signatories remain unchanged.
     */
    void updateFinalizedReport(
            String snapshot,
            String detailsJson,
            String footnote,
            String storageKey
    ) {
        requireFinalized();

        if (snapshot == null || snapshot.isBlank()) {
            throw new IllegalArgumentException(
                    "Report snapshot cannot be empty."
            );
        }

        if (detailsJson == null || detailsJson.isBlank()) {
            throw new IllegalArgumentException(
                    "Report details cannot be empty."
            );
        }

        if (storageKey == null || storageKey.isBlank()) {
            throw new IllegalArgumentException(
                    "PDF storage key cannot be empty."
            );
        }

        this.snapshotJson = snapshot;
        this.reportDetailsJson = detailsJson;
        this.summaryNotes = normalizeNotes(footnote);
        this.finalPdfStorageKey = storageKey;
    }

    void replaceFinalPdfStorageKey(String storageKey) {
        requireFinalized();

        if (storageKey == null || storageKey.isBlank()) {
            throw new IllegalArgumentException(
                    "The finalized PDF storage key cannot be empty."
            );
        }

        this.finalPdfStorageKey = storageKey;
    }

    public void updateFinalPdfStorageKey(String storageKey) {
        requireFinalized();

        if (storageKey == null || storageKey.isBlank()) {
            throw new IllegalArgumentException(
                    "PDF storage key cannot be empty."
            );
        }

        this.finalPdfStorageKey = storageKey;
    }

    void finalizeReport(
            String snapshot,
            String storageKey,
            String reportedBy,
            String signedBy,
            String approvedBy,
            User user
    ) {
        requireDraft();

        this.snapshotJson = snapshot;
        this.finalPdfStorageKey = storageKey;
        this.reportedBy = reportedBy;
        this.signedBy = signedBy;
        this.approvedBy = approvedBy;
        this.finalizedBy = user;
        this.finalizedAt = LocalDateTime.now(REPORT_ZONE);
        this.status = ReportStatus.FINALIZED;
    }

    private String normalizeNotes(String notes) {
        if (notes == null || notes.isBlank()) {
            return null;
        }

        return notes.trim();
    }

    private void requireDraft() {
        if (status != ReportStatus.DRAFT) {
            throw new IllegalStateException(
                    "Only a draft report can be changed."
            );
        }
    }

    private void requireFinalized() {
        if (status != ReportStatus.FINALIZED) {
            throw new IllegalStateException(
                    "Only a finalized report can be modified."
            );
        }
    }

    public Long getId() {
        return id;
    }

    public int getReportYear() {
        return reportYear;
    }

    public int getReportMonth() {
        return reportMonth;
    }

    public String getSummaryNotes() {
        return summaryNotes;
    }

    public String getReportDetailsJson() {
        return reportDetailsJson;
    }

    public String getReportedBy() {
        return reportedBy;
    }

    public String getSignedBy() {
        return signedBy;
    }

    public String getApprovedBy() {
        return approvedBy;
    }

    public User getExportedBy() {
        return exportedBy;
    }

    public LocalDateTime getExportedAt() {
        return exportedAt;
    }

    public ReportStatus getStatus() {
        return status;
    }

    public String getSnapshotJson() {
        return snapshotJson;
    }

    public String getFinalPdfStorageKey() {
        return finalPdfStorageKey;
    }

    public LocalDateTime getFinalizedAt() {
        return finalizedAt;
    }

    public User getFinalizedBy() {
        return finalizedBy;
    }
}
