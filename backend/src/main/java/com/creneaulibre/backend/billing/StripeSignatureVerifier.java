package com.creneaulibre.backend.billing;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/** Checks the Stripe-Signature header: "t=&lt;unix seconds&gt;,v1=&lt;hex HMAC-SHA256&gt;[,v1=...]". */
@Component
class StripeSignatureVerifier {

    private static final long TOLERANCE_SECONDS = 300;
    private static final String ALGORITHM = "HmacSHA256";
    /** At most 12 digits: enough for thousands of years, and no overflow. */
    private static final Pattern TIMESTAMP = Pattern.compile("[0-9]{1,12}");

    private final Clock clock;

    StripeSignatureVerifier(Clock clock) {
        this.clock = clock;
    }

    /**
     * @param payload the body exactly as received: parsing and rewriting the JSON would change its signature
     * @param header may be null
     */
    boolean isValid(byte[] payload, String header, String secret) {
        if (header == null) {
            return false;
        }
        String timestamp = null;
        List<byte[]> signatures = new ArrayList<>();
        for (String element : header.split(",")) {
            String[] pair = element.strip().split("=", 2);
            if (pair.length < 2) {
                continue;
            }
            if (pair[0].equals("t")) {
                timestamp = pair[1];
            } else if (pair[0].equals("v1")) {
                try {
                    signatures.add(HexFormat.of().parseHex(pair[1]));
                } catch (IllegalArgumentException e) {
                    // Not hexadecimal: cannot match. Another v1 may still be valid.
                }
            }
        }
        if (timestamp == null || !TIMESTAMP.matcher(timestamp).matches()
                || Math.abs(clock.instant().getEpochSecond() - Long.parseLong(timestamp)) > TOLERANCE_SECONDS) {
            return false;
        }
        byte[] expected = hmac(secret, timestamp, payload);
        // MessageDigest.isEqual takes the same time wherever the first difference is.
        return signatures.stream().anyMatch(signature -> MessageDigest.isEqual(expected, signature));
    }

    private static byte[] hmac(String secret, String timestamp, byte[] payload) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(payload);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }
}
