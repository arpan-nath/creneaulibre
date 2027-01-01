package com.creneaulibre.backend.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Links sent by email or SMS: public pages of the frontend, and one public route of the API. */
@Component
public class PublicLinks {

    private final String baseUrl;
    private final String apiBaseUrl;

    public PublicLinks(@Value("${app.public-base-url}") String baseUrl,
            @Value("${app.api-public-base-url:}") String apiBaseUrl) {
        this.baseUrl = clean(baseUrl);
        this.apiBaseUrl = apiBaseUrl.isBlank() ? this.baseUrl : clean(apiBaseUrl);
    }

    public String claimUrl(String token) {
        return baseUrl + "/claim/" + token;
    }

    public String inviteUrl(String token) {
        return baseUrl + "/invite/" + token;
    }

    /** Page where the patient confirms. */
    public String unsubscribeUrl(String token) {
        return baseUrl + "/unsubscribe/" + token;
    }

    /** Called by mail software with a POST (RFC 8058): the API itself, not a page. */
    public String oneClickUnsubscribeUrl(String token) {
        return apiBaseUrl + "/api/public/unsubscribe/" + token;
    }

    private static String clean(String url) {
        return url.strip().replaceAll("/+$", "");
    }
}
