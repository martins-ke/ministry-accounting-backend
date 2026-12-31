package com.stackteck.ministry.controller;

import com.stackteck.ministry.ApiResponse;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class HealthController {

    private final String ministryName;
    private final String currency;

    public HealthController(
            @Value("${app.ministry-name}") String ministryName,
            @Value("${app.currency}") String currency) {
        this.ministryName = ministryName;
        this.currency = currency;
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, String>> health() {
        return ApiResponse.ok(
            Map.of(
                "status", "UP",
                "ministry", ministryName,
                "currency", currency
            ),
            "Service is healthy"
        );
    }
}
