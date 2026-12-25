package com.creneaulibre.backend.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Liens publics de réclamation, vers la page /claim/{token} du frontend. */
@Component
public class ClaimLinks {

    private final String baseUrl;

    public ClaimLinks(@Value("${app.public-base-url}") String baseUrl) {
        this.baseUrl = baseUrl.strip().replaceAll("/+$", "");
    }

    public String claimUrl(String token) {
        return baseUrl + "/claim/" + token;
    }
}
