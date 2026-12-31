package com.stackteck.ministry.attachment;

import com.stackteck.ministry.auth.User;
import com.stackteck.ministry.transaction.Transaction;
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
import java.time.LocalDateTime;
import java.time.ZoneId;

@Entity
@Table(name = "attachments")
public class Attachment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transaction_id")
    private Transaction transaction;

    @Column(name = "storage_key", nullable = false, unique = true, length = 128)
    private String storageKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "storage_provider", nullable = false, length = 32)
    private StorageProvider storageProvider;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Column(name = "mime_type", nullable = false, length = 100)
    private String mimeType;

    @Column(name = "file_size_bytes", nullable = false)
    private long fileSizeBytes;

    @Column(nullable = false, length = 300)
    private String caption;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AttachmentStatus status;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploaded_by", nullable = false)
    private User uploadedBy;

    @Column(name = "uploaded_at", nullable = false, updatable = false)
    private LocalDateTime uploadedAt;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    protected Attachment() {}

    Attachment(
            Transaction transaction,
            String storageKey,
            StorageProvider storageProvider,
            String originalFilename,
            String mimeType,
            long fileSizeBytes,
            String caption,
            User uploadedBy
    ) {
        this.transaction = transaction;
        this.storageKey = storageKey;
        this.storageProvider = storageProvider;
        this.originalFilename = originalFilename;
        this.mimeType = mimeType;
        this.fileSizeBytes = fileSizeBytes;
        this.caption = caption;
        this.status = AttachmentStatus.CONFIRMED;
        this.uploadedBy = uploadedBy;
    }

    @PrePersist
    void setUploadedAt() {
        if (uploadedAt == null) {
            uploadedAt = LocalDateTime.now(ZoneId.of("Africa/Nairobi"));
        }
    }

    void softDelete() {
        deletedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Transaction getTransaction() {
        return transaction;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public StorageProvider getStorageProvider() {
        return storageProvider;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getMimeType() {
        return mimeType;
    }

    public long getFileSizeBytes() {
        return fileSizeBytes;
    }

    public String getCaption() {
        return caption;
    }

    public AttachmentStatus getStatus() {
        return status;
    }

    public User getUploadedBy() {
        return uploadedBy;
    }

    public LocalDateTime getUploadedAt() {
        return uploadedAt;
    }

    public LocalDateTime getDeletedAt() {
        return deletedAt;
    }
}

enum AttachmentStatus {
    PENDING,
    CONFIRMED
}
