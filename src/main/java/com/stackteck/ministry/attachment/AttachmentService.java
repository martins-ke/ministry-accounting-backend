package com.stackteck.ministry.attachment;

import com.stackteck.ministry.audit.AuditLogService;
import com.stackteck.ministry.auth.User;
import com.stackteck.ministry.auth.UserRepository;
import com.stackteck.ministry.transaction.Transaction;
import com.stackteck.ministry.transaction.TransactionRepository;
import com.stackteck.ministry.transaction.TransactionDtos.AttachmentSummary;
import com.stackteck.ministry.transaction.TransactionDtos.UserRef;
import java.io.IOException;
import java.time.LocalDate;
import java.time.DateTimeException;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AttachmentService {

    private static final String AUDIT_ENTITY = "ATTACHMENT";
    private static final long DEFAULT_MAX_FILE_BYTES = 10 * 1024 * 1024;

    private final AttachmentRepository attachmentRepository;
    private final TransactionRepository transactionRepository;
    private final UserRepository userRepository;
    private final AuditLogService auditLogService;
    private final FileStorageService fileStorageService;
    private final long maxFileBytes;

    public AttachmentService(
            AttachmentRepository attachmentRepository,
            TransactionRepository transactionRepository,
            UserRepository userRepository,
            AuditLogService auditLogService,
            FileStorageService fileStorageService,
            @Value("${app.attachments.max-file-bytes:" + DEFAULT_MAX_FILE_BYTES + "}")
                    long maxFileBytes
    ) {
        this.attachmentRepository = attachmentRepository;
        this.transactionRepository = transactionRepository;
        this.userRepository = userRepository;
        this.auditLogService = auditLogService;
        this.fileStorageService = fileStorageService;
        this.maxFileBytes = maxFileBytes;
    }

    @Transactional
    public AttachmentSummary upload(
            User authenticatedUser,
            Long transactionId,
            MultipartFile uploadedFile,
            String caption,
            String ipAddress
    ) {
        Transaction transaction = transactionRepository.findByIdAndDeletedAtIsNull(transactionId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Transaction not found"
                ));
        return persist(authenticatedUser, transaction, uploadedFile, caption, ipAddress);
    }

    @Transactional
    public AttachmentSummary uploadGeneral(
            User authenticatedUser,
            MultipartFile uploadedFile,
            String caption,
            String ipAddress
    ) {
        return persist(authenticatedUser, null, uploadedFile, caption, ipAddress);
    }

    private AttachmentSummary persist(
            User authenticatedUser,
            Transaction transaction,
            MultipartFile uploadedFile,
            String caption,
            String ipAddress
    ) {
        User uploader = requireUser(authenticatedUser);
        String normalizedCaption = normalizeCaption(caption);
        ValidatedFile file = validate(uploadedFile);

        String extension = "application/pdf".equals(file.mimeType()) ? ".pdf" : "";
        String scope = transaction == null
                ? "general"
                : "transactions/" + transaction.getId();
        String storageKey = scope + "/" + UUID.randomUUID() + extension;
        String storedKey = fileStorageService.upload(file.contents(), storageKey, file.mimeType());

        try {
            Attachment attachment = attachmentRepository.saveAndFlush(new Attachment(
                    transaction,
                    storedKey,
                    fileStorageService.provider(),
                    file.originalFilename(),
                    file.mimeType(),
                    file.contents().length,
                    normalizedCaption,
                    uploader
            ));
            auditLogService.record(
                    uploader,
                    "ATTACHMENT_UPLOADED",
                    AUDIT_ENTITY,
                    attachment.getId(),
                    uploadAuditDetails(transaction, file, attachment),
                    ipAddress
            );
            return toSummary(attachment);
        } catch (RuntimeException persistenceError) {
            try {
                fileStorageService.delete(storedKey, file.mimeType());
            } catch (StorageException cleanupError) {
                persistenceError.addSuppressed(cleanupError);
            }
            throw persistenceError;
        }
    }

    @Transactional(readOnly = true)
    public AttachmentPageResponse listGeneral(int page, int size) {
        Page<Attachment> attachments = attachmentRepository
                .findByTransactionIsNullAndDeletedAtIsNullAndStatusOrderByUploadedAtDescIdDesc(
                        AttachmentStatus.CONFIRMED,
                        PageRequest.of(page, size)
                );
        return new AttachmentPageResponse(
                attachments.getContent().stream().map(AttachmentService::toSummary).toList(),
                attachments.getNumber(),
                attachments.getSize(),
                attachments.getTotalElements(),
                attachments.getTotalPages()
        );
    }

    @Transactional(readOnly = true)
    public List<AttachmentSummary> listForMonthlyReport(int year, int month) {
        YearMonth period;
        try {
            period = YearMonth.of(year, month);
        } catch (DateTimeException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The report year or month is invalid"
            );
        }
        LocalDate from = period.atDay(1);
        LocalDate to = period.atEndOfMonth();
        return attachmentRepository.findForMonthlyReport(
                        from,
                        to,
                        from.atStartOfDay(),
                        period.plusMonths(1).atDay(1).atStartOfDay(),
                        AttachmentStatus.CONFIRMED
                ).stream()
                .map(AttachmentService::toSummary)
                .toList();
    }

    @Transactional
    public AttachmentContent read(
            User authenticatedUser,
            Long attachmentId,
            boolean download,
            String ipAddress
    ) {
        User reader = requireUser(authenticatedUser);
        Attachment attachment = findActiveAttachment(attachmentId);
        if (attachment.getTransaction() != null) {
            requireActiveTransaction(attachment);
        }
        if (attachment.getStorageProvider() != fileStorageService.provider()) {
            throw new StorageException(
                    "No configured storage provider can retrieve this attachment.",
                    null
            );
        }

        byte[] contents = fileStorageService.download(
                attachment.getStorageKey(),
                attachment.getMimeType(),
                download
        );
        if (contents.length != attachment.getFileSizeBytes()) {
            throw new StorageException("The stored file size does not match its metadata.", null);
        }
        auditLogService.record(
                reader,
                download ? "ATTACHMENT_DOWNLOADED" : "ATTACHMENT_VIEWED",
                AUDIT_ENTITY,
                attachmentId,
                attachmentActionDetails(attachment),
                ipAddress
        );
        return new AttachmentContent(
                contents,
                attachment.getMimeType(),
                attachment.getOriginalFilename()
        );
    }

    @Transactional(readOnly = true)
    public AttachmentContent readForReport(User authenticatedUser, Long attachmentId) {
        requireUser(authenticatedUser);
        Attachment attachment = findActiveAttachment(attachmentId);
        if (attachment.getStatus() != AttachmentStatus.CONFIRMED) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Evidence is not available for report export"
            );
        }
        if (attachment.getTransaction() != null) {
            requireActiveTransaction(attachment);
        }
        if (attachment.getStorageProvider() != fileStorageService.provider()) {
            throw new StorageException(
                    "No configured storage provider can retrieve this attachment.",
                    null
            );
        }

        byte[] contents = fileStorageService.download(
                attachment.getStorageKey(),
                attachment.getMimeType(),
                false
        );
        if (contents.length != attachment.getFileSizeBytes()) {
            throw new StorageException("The stored file size does not match its metadata.", null);
        }
        return new AttachmentContent(
                contents,
                attachment.getMimeType(),
                attachment.getOriginalFilename()
        );
    }

    @Transactional
    public void delete(User authenticatedUser, Long attachmentId, String ipAddress) {
        User recorder = requireUser(authenticatedUser);
        Attachment attachment = findActiveAttachment(attachmentId);
        if (attachment.getTransaction() != null) {
            requireActiveTransaction(attachment);
        }
        if (attachment.getStorageProvider() != fileStorageService.provider()) {
            throw new StorageException(
                    "No configured storage provider can delete this attachment.",
                    null
            );
        }

        fileStorageService.delete(attachment.getStorageKey(), attachment.getMimeType());
        attachment.softDelete();
        attachmentRepository.flush();
        auditLogService.record(
                recorder,
                "ATTACHMENT_DELETED",
                AUDIT_ENTITY,
                attachmentId,
                attachmentActionDetails(attachment),
                ipAddress
        );
    }

    private Attachment findActiveAttachment(Long id) {
        return attachmentRepository.findByIdAndDeletedAtIsNull(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Attachment not found"
                ));
    }

    private Transaction requireActiveTransaction(Attachment attachment) {
        Transaction transaction = attachment.getTransaction();
        if (transaction == null || transaction.getDeletedAt() != null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Attachment not found");
        }
        return transaction;
    }

    private User requireUser(User authenticatedUser) {
        return userRepository.findById(authenticatedUser.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "The authenticated account is no longer available"
                ));
    }

    private static AttachmentSummary toSummary(Attachment attachment) {
        User uploader = attachment.getUploadedBy();
        return new AttachmentSummary(
                attachment.getId(),
                attachment.getTransaction() == null
                        ? null
                        : attachment.getTransaction().getId(),
                attachment.getStorageKey(),
                attachment.getOriginalFilename(),
                attachment.getMimeType(),
                attachment.getFileSizeBytes(),
                attachment.getCaption(),
                new UserRef(uploader.getId(), uploader.getUsername(), uploader.getFullName()),
                attachment.getUploadedAt()
        );
    }

    private static Map<String, Object> uploadAuditDetails(
            Transaction transaction,
            ValidatedFile file,
            Attachment attachment
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("transactionId", transaction == null ? null : transaction.getId());
        details.put("generalEventPhoto", transaction == null);
        details.put("originalFilename", file.originalFilename());
        details.put("storageProvider", attachment.getStorageProvider().name());
        return details;
    }

    private static Map<String, Object> attachmentActionDetails(Attachment attachment) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(
                "transactionId",
                attachment.getTransaction() == null
                        ? null
                        : attachment.getTransaction().getId()
        );
        details.put("generalEventPhoto", attachment.getTransaction() == null);
        details.put("originalFilename", attachment.getOriginalFilename());
        return details;
    }

    private String normalizeCaption(String caption) {
        if (!StringUtils.hasText(caption) || caption.trim().length() > 300) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A caption between 1 and 300 characters is required"
            );
        }
        return caption.trim();
    }

    private ValidatedFile validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The file must not be empty");
        }
        if (file.getSize() > maxFileBytes) {
            throw new ResponseStatusException(
                    HttpStatus.CONTENT_TOO_LARGE,
                    "The file exceeds the configured size limit"
            );
        }

        String filename = file.getOriginalFilename();
        if (!StringUtils.hasText(filename)
                || filename.length() > 255
                || filename.contains("/")
                || filename.contains("\\")
                || filename.contains("..")
                || filename.chars().anyMatch(Character::isISOControl)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The filename is invalid"
            );
        }

        String extension = filename.substring(filename.lastIndexOf('.') + 1)
                .toLowerCase(Locale.ROOT);
        String mimeType = switch (extension) {
            case "pdf" -> "application/pdf";
            case "jpg", "jpeg" -> "image/jpeg";
            case "png" -> "image/png";
            default -> throw new ResponseStatusException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "Only PDF, JPG, JPEG, and PNG files are supported"
            );
        };
        String suppliedMimeType = file.getContentType();
        if (StringUtils.hasText(suppliedMimeType)
                && !"application/octet-stream".equalsIgnoreCase(suppliedMimeType)
                && !mimeType.equalsIgnoreCase(suppliedMimeType)) {
            throw new ResponseStatusException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "The file content type does not match its extension"
            );
        }

        byte[] contents;
        try {
            contents = file.getBytes();
        } catch (IOException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The uploaded file could not be read",
                    exception
            );
        }
        validateSignature(contents, mimeType);
        return new ValidatedFile(filename, mimeType, contents);
    }

    private static void validateSignature(byte[] contents, String mimeType) {
        boolean valid = switch (mimeType) {
            case "application/pdf" -> startsWith(contents, new byte[] { '%', 'P', 'D', 'F', '-' });
            case "image/jpeg" -> startsWith(contents, new byte[] {
                    (byte) 0xff, (byte) 0xd8, (byte) 0xff
            });
            case "image/png" -> startsWith(contents, new byte[] {
                    (byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a
            });
            default -> false;
        };
        if (!valid) {
            throw new ResponseStatusException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "The file content does not match a supported file type"
            );
        }
    }

    private static boolean startsWith(byte[] contents, byte[] signature) {
        if (contents.length < signature.length) {
            return false;
        }
        for (int index = 0; index < signature.length; index++) {
            if (contents[index] != signature[index]) {
                return false;
            }
        }
        return true;
    }

    private record ValidatedFile(String originalFilename, String mimeType, byte[] contents) {}

    public record AttachmentContent(byte[] contents, String mimeType, String originalFilename) {}

    public record AttachmentPageResponse(
            List<AttachmentSummary> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {}
}
