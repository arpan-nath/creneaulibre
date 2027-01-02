package com.creneaulibre.backend.security;

import com.creneaulibre.backend.domain.ContactNormalizer;
import com.creneaulibre.backend.domain.UserRole;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Who may read the usage statistics. Nobody by default. Neither value may ever be logged.
 *
 * <p>Being listed is not enough: the email must also be the one of an OWNER of a clinic that is not a demo.
 *
 * @param emails comma-separated emails of the administrators (ADMIN_EMAILS), in any case; blank entries are ignored
 * @param statsToken secret expected in the X-Admin-Token header (ADMIN_STATS_TOKEN); any token is refused if it
 *     is blank or shorter than {@link #MIN_TOKEN_LENGTH}
 */
@ConfigurationProperties("app.admin")
public record AdminProperties(String emails, String statsToken) {

    public static final int MIN_TOKEN_LENGTH = 32;

    public Set<String> normalizedEmails() {
        return Set.copyOf(emailEntries());
    }

    /**
     * The entries that are not blank, in their order, trimmed and in lower case. Deliberately without any Unicode
     * normalization, which would make look-alike emails equal.
     */
    List<String> emailEntries() {
        if (emails == null) {
            return List.of();
        }
        return Arrays.stream(emails.split(","))
                .map(ContactNormalizer::lowerCaseEmail)
                .filter(Objects::nonNull)
                .toList();
    }

    public boolean isAdminEmail(String email) {
        String normalized = ContactNormalizer.lowerCaseEmail(email);
        return normalized != null && normalizedEmails().contains(normalized);
    }

    /** The administrator rule: an OWNER of a clinic that is not a demo, whose email is listed in ADMIN_EMAILS. */
    public boolean isAdminAccount(UserRole role, boolean demo, String email) {
        return role == UserRole.OWNER && !demo && isAdminEmail(email);
    }

    /** Whether a token is configured, but ignored because it would be too easy to guess. */
    boolean isTokenTooShort() {
        return statsToken != null && !statsToken.isBlank() && statsToken.length() < MIN_TOKEN_LENGTH;
    }

    /** Compares in constant time, so that the response time does not help to guess the token. */
    public boolean matchesToken(String candidate) {
        if (statsToken == null || statsToken.isBlank() || isTokenTooShort()
                || candidate == null || candidate.isBlank()) {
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
