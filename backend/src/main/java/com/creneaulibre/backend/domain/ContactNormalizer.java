package com.creneaulibre.backend.domain;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Forme canonique des coordonnées, pour les comparer et les stocker ; null si rien n'est exploitable. */
public final class ContactNormalizer {

    /** Espaces (y compris insécables), tirets de toute sorte, points et parenthèses. */
    private static final Pattern PHONE_SEPARATORS = Pattern.compile("[\\s\\p{Z}\\p{Pd}.()]+");

    /** Outside North America, whose country code is the only one that starts with 1. */
    private static final Pattern INTERNATIONAL = Pattern.compile("\\+[2-9][0-9]{7,14}");

    /**
     * With or without +1. Neither the area code nor the exchange starts with 0 or 1: this also excludes foreign numbers
     * in national format.
     */
    private static final Pattern NORTH_AMERICAN = Pattern.compile("(?:\\+?1)?([2-9][0-9]{2}[2-9][0-9]{6})");

    /** One "@", at least one dot in the domain, and no space, control or invisible character, nor empty part. */
    private static final Pattern EMAIL =
            Pattern.compile("[^\\s\\p{Z}\\p{C}@]+@[^\\s\\p{Z}\\p{C}@.]+(?:\\.[^\\s\\p{Z}\\p{C}@.]+)+");

    /** Size of the columns; also bounds the work of the pattern. */
    private static final int EMAIL_MAX_LENGTH = 255;

    private ContactNormalizer() {
    }

    /** @return null if the contact is blank or is not valid for this channel */
    public static String normalize(ContactChannel channel, String contact) {
        return switch (channel) {
            case SMS -> phone(contact);
            case EMAIL -> email(contact);
        };
    }

    /** @return null if the value is blank or is not a valid email */
    public static String email(String value) {
        String email = lowerCaseEmail(value);
        return email != null && email.length() <= EMAIL_MAX_LENGTH && EMAIL.matcher(email).matches() ? email : null;
    }

    /**
     * Same form as {@link #email}, but without any validation: for the callers that must tell an invalid email from a
     * missing one.
     */
    public static String lowerCaseEmail(String value) {
        return value == null || value.isBlank() ? null : value.strip().toLowerCase(Locale.ROOT);
    }

    /**
     * E.164 form of a phone number, once its separators are removed. A North American number, with or without its
     * leading 1 or +1, must follow the numbering plan: ten digits, with an area code and an exchange that both start
     * with 2 to 9. Any other number needs its "+" and 8 to 15 digits.
     *
     * @return null if the value is blank or is not a valid phone number
     */
    public static String phone(String value) {
        if (value == null) {
            return null;
        }
        String compact = PHONE_SEPARATORS.matcher(value).replaceAll("");
        if (INTERNATIONAL.matcher(compact).matches()) {
            return compact;
        }
        Matcher northAmerican = NORTH_AMERICAN.matcher(compact);
        return northAmerican.matches() ? "+1" + northAmerican.group(1) : null;
    }
}
