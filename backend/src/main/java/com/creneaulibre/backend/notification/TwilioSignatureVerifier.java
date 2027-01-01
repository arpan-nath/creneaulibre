package com.creneaulibre.backend.notification;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Checks the X-Twilio-Signature header: base64 HMAC-SHA1, keyed by the auth token, of the URL followed by the name and
 * the value of each form parameter, sorted by name.
 *
 * @see <a href="https://www.twilio.com/docs/usage/webhooks/webhooks-security">Twilio webhooks security</a>
 */
@Component
class TwilioSignatureVerifier {

    private static final String ALGORITHM = "HmacSHA1";

    /**
     * @param url the URL configured in Twilio, with its query string
     * @param form parameters of the body only
     * @param signature may be null
     * @param authToken nothing is valid if it is blank
     */
    boolean isValid(String url, Map<String, List<String>> form, String signature, String authToken) {
        if (signature == null || authToken == null || authToken.isBlank()) {
            return false;
        }
        StringBuilder signed = new StringBuilder(url);
        // Like the libraries of Twilio, for a name that is repeated.
        new TreeMap<>(form).forEach((name, values) ->
                values.stream().distinct().sorted().forEach(value -> signed.append(name).append(value)));
        String expected = Base64.getEncoder().encodeToString(hmac(authToken, signed.toString()));
        // MessageDigest.isEqual takes the same time wherever the first difference is.
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] hmac(String authToken, String signed) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(authToken.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return mac.doFinal(signed.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA1 unavailable", e);
        }
    }
}
