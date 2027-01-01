package com.creneaulibre.backend.notification;

import java.util.stream.Collectors;

/**
 * Character set of GSM 03.38 (3GPP TS 23.038): basic 7-bit table and its extension. A single character outside of it
 * makes the whole SMS switch to UCS-2, whose segments hold 70 characters instead of 160.
 *
 * <p>Some accented letters are missing: there is a lower case "e" with an acute, a grave, but no circumflex accent;
 * and the only cedilla is in upper case.
 */
public final class Gsm7 {

    /** In the order of the table, 16 characters per line; the escape character (0x1B) is left out. */
    static final String BASIC = "@£$¥èéùìòÇ\nØø\rÅå"
            + "Δ_ΦΓΛΩΠΨΣΘΞÆæßÉ"
            + " !\"#¤%&'()*+,-./"
            + "0123456789:;<=>?"
            + "¡ABCDEFGHIJKLMNO"
            + "PQRSTUVWXYZÄÖÑÜ§"
            + "¿abcdefghijklmno"
            + "pqrstuvwxyzäöñüà";

    /** Each of these takes the place of two characters. */
    static final String EXTENSION = "\f^{}\\[~]|€";

    private Gsm7() {
    }

    public static boolean isEncodable(String text) {
        return unsupported(text).isEmpty();
    }

    /** The characters that are not in GSM-7, once each, for the messages of the tests. */
    public static String unsupported(String text) {
        return text.codePoints()
                .filter(character -> BASIC.indexOf(character) < 0 && EXTENSION.indexOf(character) < 0)
                .distinct().mapToObj(Character::toString).collect(Collectors.joining());
    }
}
