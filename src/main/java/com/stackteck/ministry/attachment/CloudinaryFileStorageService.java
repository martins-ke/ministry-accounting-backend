package com.stackteck.ministry.attachment;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Service
public class CloudinaryFileStorageService implements FileStorageService {

    private static final long DOWNLOAD_URL_LIFETIME_SECONDS = 300;
    private final Cloudinary cloudinary;
    private final RestClient restClient;

    @Autowired
    public CloudinaryFileStorageService(Cloudinary cloudinary) {
        this(cloudinary, RestClient.builder()
                .requestFactory(createRequestFactory()));
    }

    CloudinaryFileStorageService(Cloudinary cloudinary, RestClient.Builder restClientBuilder) {
        this.cloudinary = cloudinary;
        this.restClient = restClientBuilder.build();
    }

    private static org.springframework.http.client.ClientHttpRequestFactory createRequestFactory() {
        org.apache.hc.client5.http.config.RequestConfig requestConfig =
                org.apache.hc.client5.http.config.RequestConfig.custom()
                        .setConnectTimeout(org.apache.hc.core5.util.Timeout.ofSeconds(5))
                        .setConnectionRequestTimeout(org.apache.hc.core5.util.Timeout.ofSeconds(5))
                        .setResponseTimeout(org.apache.hc.core5.util.Timeout.ofSeconds(15))
                        .build();

        org.apache.hc.client5.http.impl.classic.CloseableHttpClient httpClient =
                org.apache.hc.client5.http.impl.classic.HttpClients.custom()
                        .setDefaultRequestConfig(requestConfig)
                        .disableAutomaticRetries()
                        .build();

        return new org.springframework.http.client.HttpComponentsClientHttpRequestFactory(httpClient);
    }

    @Override
    public StorageProvider provider() {
        return StorageProvider.CLOUDINARY;
    }

    @Override
    public String upload(byte[] contents, String storageKey, String mimeType) {
        try {
            Map<?, ?> result = cloudinary.uploader().upload(
                    contents,
                    ObjectUtils.asMap(
                            "resource_type", resourceType(mimeType),
                            "type", "authenticated",
                            "public_id", storageKey,
                            "overwrite", false,
                            "use_filename", false,
                            "unique_filename", false,
                            "headers", "X-Robots-Tag: noindex"
                    )
            );
            Object publicId = result.get("public_id");
            if (!storageKey.equals(publicId)) {
                throw new StorageException(
                        "Cloudinary returned an unexpected storage identifier.",
                        null
                );
            }
            return storageKey;
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof StorageException storageException) {
                throw storageException;
            }
            throw new StorageException("Cloudinary upload failed.", exception);
        }
    }

    @Override
    public byte[] download(String storageKey, String mimeType, boolean attachment) {
        try {
            long timestamp = Instant.now().getEpochSecond();
            String downloadUrl = privateDownloadUrl(
                    storageKey,
                    fileFormat(mimeType),
                    resourceType(mimeType),
                    attachment,
                    timestamp
            );
            byte[] contents = restClient.get()
                    .uri(downloadUrl)
                    .retrieve()
                    .body(byte[].class);
            if (contents == null) {
                throw new StorageException("Cloudinary returned an empty file.", null);
            }
            return contents;
        } catch (Exception exception) {
            if (exception instanceof StorageException storageException) {
                throw storageException;
            }
            if (exception instanceof RestClientResponseException responseException) {
                throw new StorageException(
                        "Cloudinary download failed with HTTP status "
                                + responseException.getStatusCode().value()
                                + providerDiagnostics(responseException),
                        responseException
                );
            }
            throw new StorageException(
                    "Cloudinary download failed (" + exception.getClass().getSimpleName() + ").",
                    exception
            );
        }
    }

    private String privateDownloadUrl(
            String publicId,
            String format,
            String resourceType,
            boolean attachment,
            long timestamp
    ) throws Exception {
        long expiresAt = timestamp + DOWNLOAD_URL_LIFETIME_SECONDS;
        Map<String, Object> options = new HashMap<>();
        options.put("resource_type", resourceType);
        options.put("type", "authenticated");
        options.put("expires_at", expiresAt);
        options.put("attachment", attachment);
        if (!publicId.contains("/")) {
            return cloudinary.privateDownload(publicId, format, options);
        }

        Map<String, Object> signedParameters = new HashMap<>();
        signedParameters.put("public_id", publicId);
        signedParameters.put("format", format);
        signedParameters.put("attachment", attachment);
        signedParameters.put("type", "authenticated");
        signedParameters.put("expires_at", expiresAt);
        signedParameters.put("timestamp", timestamp);
        
        cloudinary.signRequest(signedParameters, options);

        Map<String, Object> urlParameters = new LinkedHashMap<>(signedParameters);
        String query = urlParameters.entrySet().stream()
                .map(entry -> encodeQueryParameter(entry.getKey(), entry.getValue()))
                .collect(Collectors.joining("&"));
        return cloudinary.cloudinaryApiUrl("download", options) + "?" + query;
    }

    private static String providerDiagnostics(RestClientResponseException exception) {
        String header = exception.getResponseHeaders() == null
                ? null
                : exception.getResponseHeaders().getFirst("X-Cld-Error");
        String body = exception.getResponseBodyAsString(StandardCharsets.UTF_8);
        String safeHeader = sanitizeProviderDetail(header);
        String safeBody = sanitizeProviderDetail(body);
        StringBuilder diagnostics = new StringBuilder();
        if (safeHeader != null) {
            diagnostics.append(" X-Cld-Error: ").append(safeHeader);
        }
        if (safeBody != null) {
            diagnostics.append(" Response: ").append(safeBody);
        }
        return diagnostics.toString();
    }

    private static String sanitizeProviderDetail(String detail) {
        if (detail == null || detail.isBlank()) {
            return null;
        }
        String sanitized = detail
                .replaceAll(
                        "(?i)(invalid\\s+signature)\\s+[0-9a-f]{20,}",
                        "$1 [redacted]"
                )
                .replaceAll(
                        "(?i)(api_key|api_secret|signature|token)[\"'=:\\s]+[^\"&\\s,}]+",
                        "$1=[redacted]"
                )
                .replaceAll("(?i)https?://[^\\s\"'<>]+", "[URL redacted]")
                .replaceAll("[\\r\\n\\t]+", " ")
                .trim();
        return sanitized.length() > 400
                ? sanitized.substring(0, 400) + "..."
                : sanitized;
    }

    private static String encodeQueryParameter(String name, Object value) {
        String encodedValue = URLEncoder.encode(
                String.valueOf(value),
                StandardCharsets.UTF_8
        );
        if ("public_id".equals(name)) {
            encodedValue = encodedValue.replace("%2F", "/");
        }
        return URLEncoder.encode(name, StandardCharsets.UTF_8) + "=" + encodedValue;
    }

    @Override
    public void delete(String storageKey, String mimeType) {
        try {
            Map<?, ?> result = cloudinary.uploader().destroy(
                    storageKey,
                    ObjectUtils.asMap(
                            "resource_type", resourceType(mimeType),
                            "type", "authenticated",
                            "invalidate", true
                    )
            );
            Object deletionResult = result.get("result");
            if (!"ok".equals(deletionResult) && !"not found".equals(deletionResult)) {
                throw new StorageException("Cloudinary could not delete the file.", null);
            }
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof StorageException storageException) {
                throw storageException;
            }
            throw new StorageException("Cloudinary delete failed.", exception);
        }
    }

    private static String resourceType(String mimeType) {
        return "application/pdf".equals(mimeType) ? "raw" : "image";
    }

    private static String fileFormat(String mimeType) {
        return switch (mimeType) {
            case "application/pdf" -> "pdf";
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            default -> throw new IllegalArgumentException("Unsupported attachment MIME type.");
        };
    }
}
