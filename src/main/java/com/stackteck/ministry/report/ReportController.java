package com.stackteck.ministry.report;

import com.stackteck.ministry.ApiResponse;
import com.stackteck.ministry.auth.User;
import com.stackteck.ministry.report.ReportDtos.FinalizeReportRequest;
import com.stackteck.ministry.report.ReportDtos.GenerateReportRequest;
import com.stackteck.ministry.report.ReportDtos.MonthlyReportList;
import com.stackteck.ministry.report.ReportDtos.MonthlyReportResponse;
import com.stackteck.ministry.report.ReportDtos.UpdateReportDetailsRequest;
import com.stackteck.ministry.report.ReportDtos.UpdateReportNotesRequest;
import com.stackteck.ministry.report.ReportDtos.UpdateReportRequest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('RECORDER', 'VIEWER')")
    public ApiResponse<MonthlyReportList> list() {
        return ApiResponse.ok(reportService.list());
    }

    @PostMapping("/generate")
    @PreAuthorize("hasRole('RECORDER')")
    public ApiResponse<MonthlyReportResponse> generate(
            @AuthenticationPrincipal User user,
            @Valid @RequestBody GenerateReportRequest request,
            HttpServletRequest servletRequest
    ) {
        return ApiResponse.ok(
                reportService.generate(
                        user,
                        request.year(),
                        request.month(),
                        request.notes(),
                        servletRequest.getRemoteAddr()
                ),
                "Draft report ready for review"
        );
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('RECORDER', 'VIEWER')")
    public ApiResponse<MonthlyReportResponse> get(
            @PathVariable @Min(1) Long id
    ) {
        return ApiResponse.ok(reportService.get(id));
    }

    @PutMapping("/{id}/details")
    @PreAuthorize("hasRole('RECORDER')")
    public ApiResponse<MonthlyReportResponse> updateDetails(
            @PathVariable @Min(1) Long id,
            @Valid @RequestBody UpdateReportDetailsRequest request,
            @AuthenticationPrincipal User user,
            HttpServletRequest servletRequest
    ) {
        return ApiResponse.ok(
                reportService.updateDetails(
                        id,
                        request,
                        user,
                        servletRequest.getRemoteAddr()
                ),
                "Report details saved"
        );
    }

    @PutMapping("/{id}/notes")
    @PreAuthorize("hasRole('RECORDER')")
    public ApiResponse<MonthlyReportResponse> updateNotes(
            @PathVariable @Min(1) Long id,
            @Valid @RequestBody UpdateReportNotesRequest request,
            @AuthenticationPrincipal User user,
            HttpServletRequest servletRequest
    ) {
        return ApiResponse.ok(
                reportService.updateNotes(
                        id,
                        request,
                        user,
                        servletRequest.getRemoteAddr()
                ),
                "Report notes saved"
        );
    }

    @PostMapping("/{id}/finalize")
    @PreAuthorize("hasRole('RECORDER')")
    public ApiResponse<MonthlyReportResponse> finalizeReport(
            @PathVariable @Min(1) Long id,
            @Valid @RequestBody FinalizeReportRequest request,
            @AuthenticationPrincipal User user,
            HttpServletRequest servletRequest
    ) {
        return ApiResponse.ok(
                reportService.finalizeReport(
                        id,
                        request,
                        user,
                        servletRequest.getRemoteAddr()
                ),
                "Report finalized and preserved"
        );
    }

    @GetMapping("/monthly/preview")
    @PreAuthorize("hasAnyRole('RECORDER', 'VIEWER')")
    public ApiResponse<MonthlyReportResponse> preview(
            @RequestParam @Min(2000) @Max(2100) int year,
            @RequestParam @Min(1) @Max(12) int month
    ) {
        return ApiResponse.ok(reportService.preview(year, month));
    }

    @GetMapping("/monthly/download")
    @PreAuthorize("hasAnyRole('RECORDER', 'VIEWER')")
    public ResponseEntity<byte[]> download(
            @AuthenticationPrincipal User user,
            @RequestParam @Min(2000) @Max(2100) int year,
            @RequestParam @Min(1) @Max(12) int month,
            HttpServletRequest servletRequest
    ) {
        ReportService.ReportDownload download =
                reportService.downloadFinalized(
                        year,
                        month,
                        servletRequest.getRemoteAddr()
                );

        reportService.recordPdfExport(
                download.reportId(),
                user,
                servletRequest.getRemoteAddr()
        );

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(download.contents().length)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(download.filename())
                                .build()
                                .toString()
                )
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .body(download.contents());
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('RECORDER')")
    public ApiResponse<MonthlyReportResponse> updateReport(
            @PathVariable @Min(1) Long id,
            @Valid @RequestBody UpdateReportRequest request,
            @AuthenticationPrincipal User user,
            HttpServletRequest servletRequest
    ) {
        return ApiResponse.ok(
                reportService.updateReport(
                        id,
                        request,
                        user,
                        servletRequest.getRemoteAddr()
                ),
                "Report updated and PDF regenerated."
        );
    }
}