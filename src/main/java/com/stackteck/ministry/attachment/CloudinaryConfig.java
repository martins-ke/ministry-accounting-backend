package com.stackteck.ministry.attachment;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
class CloudinaryConfig {

    @Bean
    Cloudinary cloudinary(
            @Value("${cloudinary.cloud-name:}") String cloudName,
            @Value("${cloudinary.api-key:}") String apiKey,
            @Value("${cloudinary.api-secret:}") String apiSecret
    ) {
        List<String> missing = new ArrayList<>();
        if (!isConfigured(cloudName, "your_cloud_name")) {
            missing.add("CLOUDINARY_CLOUD_NAME");
        }
        if (!isConfigured(apiKey, "your_api_key")) {
            missing.add("CLOUDINARY_API_KEY");
        }
        if (!isConfigured(apiSecret, "your_api_secret")) {
            missing.add("CLOUDINARY_API_SECRET");
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "Cloudinary is not configured. Set " + String.join(", ", missing) + "."
            );
        }

        return new Cloudinary(ObjectUtils.asMap(
                "cloud_name", cloudName.trim(),
                "api_key", apiKey.trim(),
                "api_secret", apiSecret.trim(),
                "secure", true
        ));
    }

    private static boolean isConfigured(String value, String placeholder) {
        return StringUtils.hasText(value) && !placeholder.equalsIgnoreCase(value.trim());
    }
}
