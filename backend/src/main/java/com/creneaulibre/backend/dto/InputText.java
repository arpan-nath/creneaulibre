package com.creneaulibre.backend.dto;

/** Nettoyage des textes reçus, appliqué avant la validation. */
final class InputText {

    /** Même règle que le frontend ; les longueurs bornées évitent un temps d'analyse quadratique. */
    static final String EMAIL_PATTERN = "[^\\s@]{1,255}@[^\\s@]{1,255}\\.[^\\s@]{1,255}";

    private InputText() {
    }

    static String strip(String value) {
        return value == null ? null : value.strip();
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
