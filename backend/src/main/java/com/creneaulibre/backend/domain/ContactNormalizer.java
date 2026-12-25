package com.creneaulibre.backend.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/** Forme canonique des coordonnées, pour les comparer et les stocker ; null si rien n'est exploitable. */
public final class ContactNormalizer {

    /** Espaces (y compris insécables), tirets de toute sorte, points et parenthèses. */
    private static final Pattern PHONE_SEPARATORS = Pattern.compile("[\\s\\p{Z}\\p{Pd}.()]+");

    private ContactNormalizer() {
    }

    public static String email(String value) {
        return value == null || value.isBlank() ? null : value.strip().toLowerCase(Locale.ROOT);
    }

    /** Aucun indicatif n'est ajouté : « 514 555-0199 » et « +1 514 555-0199 » restent distincts. */
    public static String phone(String value) {
        if (value == null) {
            return null;
        }
        String compact = PHONE_SEPARATORS.matcher(value).replaceAll("");
        return compact.isEmpty() ? null : compact;
    }
}
