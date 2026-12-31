package com.stackteck.ministry.transaction;

import com.stackteck.ministry.ApiResponse;
import com.stackteck.ministry.auth.User;
import com.stackteck.ministry.transaction.TransactionDtos.CreateTransactionRequest;
import com.stackteck.ministry.transaction.TransactionDtos.TransactionDetail;
import com.stackteck.ministry.transaction.TransactionDtos.TransactionPageResponse;
import com.stackteck.ministry.transaction.TransactionDtos.UpdateTransactionRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@RequestMapping("/api/transactions")
public class TransactionController {

    private final TransactionService transactionService;

    public TransactionController(TransactionService transactionService) {
        this.transactionService = transactionService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('RECORDER', 'VIEWER')")
    public ApiResponse<TransactionPageResponse> list(
            @RequestParam(required = false)
            @DateTimeFormat(pattern = "yyyy-MM") YearMonth month,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) @Size(max = 100) String category,
            @RequestParam(required = false) Boolean missingEvidence,
            @RequestParam(required = false, name = "q") @Size(max = 200) String query,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ApiResponse.ok(
                transactionService.list(
                        month, from, to, type, category, missingEvidence, query, page, size
                )
        );
    }

    @GetMapping("/categories")
    @PreAuthorize("hasAnyRole('RECORDER', 'VIEWER')")
    public ApiResponse<List<String>> categories(
            @RequestParam(required = false) @Size(max = 100) String q
    ) {
        return ApiResponse.ok(transactionService.categories(q));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('RECORDER', 'VIEWER')")
    public ApiResponse<TransactionDetail> get(@PathVariable @Min(1) Long id) {
        return ApiResponse.ok(transactionService.get(id));
    }

    @PostMapping
    @PreAuthorize("hasRole('RECORDER')")
    public ResponseEntity<ApiResponse<TransactionDetail>> create(
            @AuthenticationPrincipal User user,
            @Valid @RequestBody CreateTransactionRequest request,
            HttpServletRequest servletRequest
    ) {
        TransactionDetail created = transactionService.create(
                user,
                request,
                servletRequest.getRemoteAddr()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(created, "Transaction created"));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('RECORDER')")
    public ApiResponse<TransactionDetail> update(
            @AuthenticationPrincipal User user,
            @PathVariable @Min(1) Long id,
            @Valid @RequestBody UpdateTransactionRequest request,
            HttpServletRequest servletRequest
    ) {
        return ApiResponse.ok(
                transactionService.update(
                        user,
                        id,
                        request,
                        servletRequest.getRemoteAddr()
                ),
                "Transaction updated"
        );
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('RECORDER')")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal User user,
            @PathVariable @Min(1) Long id,
            HttpServletRequest servletRequest
    ) {
        transactionService.delete(user, id, servletRequest.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }
}
