package com.creneaulibre.backend.security;

import com.creneaulibre.backend.domain.ContactNormalizer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Who may read the usage statistics. Nobody by default. Neither value may ever be logged.
 *
 * @param emails comma-separated emails of the administrators (ADMIN_EMAILS), in any case; blank entries are ignored
 * @param statsToken secret expected in the X-Admin-Token header (ADMIN_STATS_TOKEN); blank to refuse any token
 */
@ConfigurationProperties("app.admin")
public record AdminProperties(String emails, String statsToken) {

    /** Trimmed and in lower case. */
    public Set<String> normalizedEmails() {
        if (emails == null) {
            return Set.of();
        }
        return Arrays.stream(emails.split(","))
                .map(ContactNormalizer::email)
                .filter(Objects::nonNull)
                .collect(Collectors.toUnmodifiableSet());
    }

    public boolean isAdminEmail(String email) {
        String normalized = ContactNormalizer.email(email);
        return normalized != null && normalizedEmails().contains(normalized);
    }

    /** Compares in constant time, so that the response time does not help to guess the token. */
    public boolean matchesToken(String candidate) {
        if (statsToken == null || statsToken.isBlank() || candidate == null || candidate.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                statsToken.getBytes(StandardCharsets.UTF_8), candidate.getBytes(StandardCharsets.UTF_8));
    }

    /** Never print the emails nor the token. */
    @Override
    public String toString() {
        return "AdminProperties[redacted]";
    }
}
