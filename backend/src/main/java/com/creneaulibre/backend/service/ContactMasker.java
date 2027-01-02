package com.creneaulibre.backend.service;

/** Masks patient phone numbers and email addresses for clinic delivery views without exposing full PII. */
public final class ContactMasker {

    private static final String DOTS = "\u2022\u2022\u2022";

    private ContactMasker() {
    }

    /** Formats a phone number as {@code •••-•••-1234} using its last 4 digits. */
    public static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return DOTS + "-" + DOTS + "-" + DOTS + "\u2022";
        }
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < phone.length(); i++) {
            char c = phone.charAt(i);
            if (c >= '0' && c <= '9') {
                digits.append(c);
            }
        }
        if (digits.length() < 4) {
            return DOTS + "-" + DOTS + "-" + DOTS + "\u2022";
        }
        return DOTS + "-" + DOTS + "-" + digits.substring(digits.length() - 4);
    }

    /** Formats an email address as {@code a•••@domain}, or {@code •••@domain} if the local part has one character. */
    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return DOTS;
        }
        String trimmed = email.strip();
        int at = trimmed.indexOf('@');
        if (at <= 0 || at >= trimmed.length() - 1) {
            return DOTS;
        }
        // A local part of one character would be shown entirely.
        return (at == 1 ? DOTS : trimmed.charAt(0) + DOTS) + trimmed.substring(at);
    }
}
