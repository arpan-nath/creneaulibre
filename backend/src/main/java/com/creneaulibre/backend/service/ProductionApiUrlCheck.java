package com.creneaulibre.backend.service;

import java.net.URI;
import java.net.URISyntaxException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** In production, never fall back to the frontend nor send an insecure API link to patients or mail providers. */
@Component
@Profile("prod")
class ProductionApiUrlCheck {

    ProductionApiUrlCheck(@Value("${app.api-public-base-url:}") String apiBaseUrl) {
        if (!isHttps(apiBaseUrl)) {
            throw new IllegalStateException("APP_API_PUBLIC_BASE_URL is required in production and must be an https:// "
                    + "URL of this API, for example https://api.creneaulibre.ca.");
        }
    }

    private static boolean isHttps(String value) {
        if (value == null || !value.startsWith("https://")) {
            return false;
        }
        try {
            URI uri = new URI(value);
            return uri.getHost() != null && !uri.getHost().isBlank() && uri.getUserInfo() == null
                    && uri.getQuery() == null && uri.getFragment() == null;
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
