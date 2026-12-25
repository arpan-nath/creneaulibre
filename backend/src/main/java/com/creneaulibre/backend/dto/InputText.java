package com.creneaulibre.backend.dto;

import java.nio.charset.StandardCharsets;

/** Nettoyage des textes reçus, appliqué avant la validation. */
final class InputText {

    /** Même règle que le frontend ; les longueurs bornées évitent un temps d'analyse quadratique. */
    static final String EMAIL_PATTERN = "[^\\s@]{1,255}@[^\\s@]{1,255}\\.[^\\s@]{1,255}";

    /** Limit of the BCrypt algorithm, in bytes: a longer password would be truncated or refused. */
    private static final int BCRYPT_MAX_BYTES = 72;

    private InputText() {
    }

    static String strip(String value) {
        return value == null ? null : value.strip();
    }

    static boolean isWithinBcryptLimit(String password) {
        return password == null || password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES;
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
