package com.stackteck.ministry.attachment;

import com.stackteck.ministry.ApiResponse;
import com.stackteck.ministry.auth.User;
import com.stackteck.ministry.attachment.AttachmentService.AttachmentPageResponse;
import com.stackteck.ministry.transaction.TransactionDtos.AttachmentSummary;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Validated
@RestController
public class AttachmentController {

    private final AttachmentService attachmentService;

    public AttachmentController(AttachmentService attachmentService) {
        this.attachmentService = attachmentService;
    }

    @GetMapping("/api/attachments")
    @PreAuthorize("hasAnyRole('RECORDER', 'VIEWER')")
    public ApiResponse<AttachmentPageResponse> listGeneral(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "24") @Min(1) @Max(100) int size
    ) {
        return ApiResponse.ok(attachmentService.listGeneral(page, size));
    }

    @GetMapping("/api/attachments/monthly")
    @PreAuthorize("hasAnyRole('RECORDER', 'VIEWER')")
    public ApiResponse<List<AttachmentSummary>> listForMonthlyReport(
            @RequestParam @Min(2000) @Max(2100) int year,
            @RequestParam @Min(1) @Max(12) int month
    ) {
        return ApiResponse.ok(attachmentService.listForMonthlyReport(year, month));
    }

    @PostMapping(path = "/api/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('RECORDER')")
    public ResponseEntity<ApiResponse<AttachmentSummary>> uploadGeneral(
            @AuthenticationPrincipal User user,
            @RequestPart("file") MultipartFile file,
            @RequestParam("caption") @NotBlank @Size(max = 300) String caption,
            HttpServletRequest request
    ) {
        AttachmentSummary attachment = attachmentService.uploadGeneral(
                user,
                file,
                caption,
                request.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(attachment, "Event photo uploaded"));
    }

    @PostMapping(
            path = "/api/transactions/{transactionId}/attachments",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    @PreAuthorize("hasRole('RECORDER')")
    public ResponseEntity<ApiResponse<AttachmentSummary>> upload(
            @AuthenticationPrincipal User user,
            @PathVariable @Min(1) Long transactionId,
            @RequestPart("file") MultipartFile file,
            @RequestParam("caption") @NotBlank @Size(max = 300) String caption,
            HttpServletRequest request
    ) {
        AttachmentSummary attachment = attachmentService.upload(
                user,
                transactionId,
                file,
                caption,
                request.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(attachment, "Evidence uploaded"));
    }

    @GetMapping("/api/attachments/{id}")
    @PreAuthorize("hasAnyRole('RECORDER', 'VIEWER')")
    public ResponseEntity<byte[]> view(
            @AuthenticationPrincipal User user,
            @PathVariable @Min(1) Long id,
            HttpServletRequest request
    ) {
        return fileResponse(attachmentService.read(user, id, false, request.getRemoteAddr()), false);
    }

    @GetMapping("/api/attachments/{id}/download")
    @PreAuthorize("hasAnyRole('RECORDER', 'VIEWER')")
    public ResponseEntity<byte[]> download(
            @AuthenticationPrincipal User user,
            @PathVariable @Min(1) Long id,
            HttpServletRequest request
    ) {
        return fileResponse(attachmentService.read(user, id, true, request.getRemoteAddr()), true);
    }

    @DeleteMapping("/api/attachments/{id}")
    @PreAuthorize("hasRole('RECORDER')")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal User user,
            @PathVariable @Min(1) Long id,
            HttpServletRequest request
    ) {
        attachmentService.delete(user, id, request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<byte[]> fileResponse(
            AttachmentService.AttachmentContent file,
            boolean download
    ) {
        String dispositionType = download ? "attachment" : "inline";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.mimeType()))
                .contentLength(file.contents().length)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.builder(dispositionType)
                                .filename(file.originalFilename(), StandardCharsets.UTF_8)
                                .build()
                                .toString()
                )
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .body(file.contents());
    }
}
