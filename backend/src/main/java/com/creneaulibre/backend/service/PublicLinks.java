package com.creneaulibre.backend.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Links to the public pages of the frontend. */
@Component
public class PublicLinks {

    private final String baseUrl;

    public PublicLinks(@Value("${app.public-base-url}") String baseUrl) {
        this.baseUrl = baseUrl.strip().replaceAll("/+$", "");
    }

    public String claimUrl(String token) {
        return baseUrl + "/claim/" + token;
    }

    public String inviteUrl(String token) {
        return baseUrl + "/invite/" + token;
    }
}
