package com.creneaulibre.backend.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Réglages des JWT. Une valeur invalide empêche l'application de démarrer.
 *
 * @param secret clé HMAC-SHA256 (variable JWT_SECRET), d'au moins 32 octets, soit 256 bits (RFC 7518, 3.2)
 * @param expiration durée de validité d'un jeton (variable JWT_EXPIRATION, ex. 12h, 30m)
 */
@ConfigurationProperties("app.jwt")
public record JwtProperties(String secret, Duration expiration) {

    private static final int MIN_SECRET_BYTES = 32;

    public JwtProperties {
        if (secret == null || secret.isBlank()
                || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException("JWT_SECRET doit être définie et contenir au moins "
                    + MIN_SECRET_BYTES + " octets (256 bits), par exemple : openssl rand -hex 32");
        }
        if (expiration == null || expiration.toSeconds() < 1) {
            throw new IllegalArgumentException("JWT_EXPIRATION doit être d'au moins une seconde");
        }
    }

    /** Ne pas journaliser la clé. */
    @Override
    public String toString() {
        return "JwtProperties[expiration=" + expiration + "]";
    }
}
