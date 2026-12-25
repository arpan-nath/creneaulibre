package com.creneaulibre.backend.domain;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Forme canonique des coordonnées, pour les comparer et les stocker ; null si rien n'est exploitable. */
public final class ContactNormalizer {

    /** Espaces (y compris insécables), tirets de toute sorte, points et parenthèses. */
    private static final Pattern PHONE_SEPARATORS = Pattern.compile("[\\s\\p{Z}\\p{Pd}.()]+");

    private static final Pattern E164 = Pattern.compile("\\+[1-9][0-9]{7,14}");

    /** Neither the area code nor the exchange starts with 0 or 1: this excludes foreign numbers in national format. */
    private static final Pattern NORTH_AMERICAN = Pattern.compile("1?([2-9][0-9]{2}[2-9][0-9]{6})");

    private ContactNormalizer() {
    }

    public static String email(String value) {
        return value == null || value.isBlank() ? null : value.strip().toLowerCase(Locale.ROOT);
    }

    /**
     * E.164 form of a phone number, once its separators are removed: "+" and 8 to 15 digits are kept as is; a North
     * American number, with or without its leading 1, gets the +1 prefix.
     *
     * @return null if the value is blank or is not a valid phone number
     */
    public static String phone(String value) {
        if (value == null) {
            return null;
        }
        String compact = PHONE_SEPARATORS.matcher(value).replaceAll("");
        if (E164.matcher(compact).matches()) {
            return compact;
        }
        Matcher northAmerican = NORTH_AMERICAN.matcher(compact);
        return northAmerican.matches() ? "+1" + northAmerican.group(1) : null;
    }
}
