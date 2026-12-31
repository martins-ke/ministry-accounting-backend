package com.stackteck.ministry.attachment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.cloudinary.Cloudinary;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class CloudinaryFileStorageServiceTest {

    @Test
    void folderedPublicIdKeepsSlashesInSignedDownloadRequest() throws Exception {
        Cloudinary cloudinary = mock(Cloudinary.class);
        when(cloudinary.cloudinaryApiUrl(eq("download"), anyMap()))
                .thenReturn("https://cloudinary.test/raw/download");
        doAnswer(invocation -> {
            Map<String, Object> parameters = invocation.getArgument(0);
            parameters.put("api_key", "test-api-key");
            parameters.put("signature", "test-signature");
            return null;
        }).when(cloudinary).signRequest(anyMap(), anyMap());

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        byte[] expected = "%PDF-test".getBytes();
        server.expect(request -> {
            String query = request.getURI().getRawQuery();
            assertThat(query).contains("public_id=transactions/7/receipt.pdf");
            assertThat(query).doesNotContain("public_id=transactions%2F");
        }).andRespond(withSuccess(expected, MediaType.APPLICATION_PDF));

        CloudinaryFileStorageService storage =
                new CloudinaryFileStorageService(cloudinary, builder);
        byte[] actual = storage.download(
                "transactions/7/receipt.pdf",
                "application/pdf",
                true
        );

        assertThat(actual).containsExactly(expected);
        server.verify();
        verify(cloudinary).signRequest(anyMap(), anyMap());
    }

    @Test
    void downloadFailureIncludesSafeCloudinaryDiagnostics() throws Exception {
        Cloudinary cloudinary = mock(Cloudinary.class);
        when(cloudinary.privateDownload(eq("receipt"), eq("jpg"), anyMap()))
                .thenReturn("https://cloudinary.test/private-download");

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(request -> assertThat(request.getURI().getHost())
                        .isEqualTo("cloudinary.test"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .header("X-Cld-Error", "Invalid Signature 0123456789abcdef0123456789abcdef")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("""
                                {"error":{"message":"Invalid Signature 0123456789abcdef0123456789abcdef https://cloudinary.test/file?signature=secret-value"}}
                                """));

        CloudinaryFileStorageService storage =
                new CloudinaryFileStorageService(cloudinary, builder);

        assertThatThrownBy(() -> storage.download("receipt", "image/jpeg", false))
                .isInstanceOf(StorageException.class)
                .hasMessageContaining("HTTP status 401")
                .hasMessageContaining("X-Cld-Error")
                .hasMessageContaining("[URL redacted]")
                .hasMessageNotContaining("0123456789abcdef")
                .hasMessageNotContaining("secret-value");
        server.verify();
        verify(cloudinary).privateDownload(eq("receipt"), eq("jpg"), anyMap());
    }
}
