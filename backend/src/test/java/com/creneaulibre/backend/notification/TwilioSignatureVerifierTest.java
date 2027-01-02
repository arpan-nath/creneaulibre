package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class TwilioSignatureVerifierTest {

    private static final String TOKEN = "12345";
    private static final String URL = "https://mycompany.com/myapp.php?foo=1&bar=2";
    private static final String SIGNATURE = "RSOYDt4T1cUTdK1PDd93/VVr8B8=";
    private static final Map<String, List<String>> FORM = Map.of(
            "To", List.of("+18005551212"), "From", List.of("+14158675309"), "Digits", List.of("1234"),
            "Caller", List.of("+14158675309"), "CallSid", List.of("CA1234567890ABCDE"));

    private final TwilioSignatureVerifier verifier = new TwilioSignatureVerifier();

    /** Example published by Twilio; also computed with openssl. */
    @Test
    void acceptsThePublishedExample() {
        assertThat(verifier.isValid(URL, FORM, SIGNATURE, TOKEN)).isTrue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "not base64!", "RSOYDt4T1cUTdK1PDd93/VVr8B9=", "RSOYDt4T1cUTdK1PDd93/VVr8B8"})
    void refusesAMissingOrWrongSignature(String signature) {
        assertThat(verifier.isValid(URL, FORM, signature, TOKEN)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"https://mycompany.com/myapp.php, 12345", "http://mycompany.com/myapp.php?foo=1&bar=2, 12345",
            "https://mycompany.com/myapp.php?foo=1&bar=2, 12346"})
    void refusesAnotherUrlOrSecret(String url, String token) {
        assertThat(verifier.isValid(url, FORM, SIGNATURE, token)).isFalse();
    }

    /** Without a secret, anyone could compute the signature. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    void refusesEverythingWithoutASecret(String token) throws Exception {
        String signature = TwilioSignatures.sign(" ", URL, Map.of());

        assertThat(verifier.isValid(URL, Map.of(), signature, token)).isFalse();
    }

    /**
     * m2: a name repeated with the same value is signed with that value twice, as Twilio does. Signed independently:
     * HMAC-SHA1 of URL + "Extra" + "a" + "Extra" + "a" + "MessageSid" + "SM1".
     */
    @Test
    void keepsIdenticalRepeatedValues() throws Exception {
        String url = "https://api.example.test/api/webhooks/twilio/status";
        StringBuilder signed = new StringBuilder(url).append("Extra").append("a").append("Extra").append("a")
                .append("MessageSid").append("SM1");
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA1");
        mac.init(new javax.crypto.spec.SecretKeySpec(TOKEN.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA1"));
        String signature = java.util.Base64.getEncoder()
                .encodeToString(mac.doFinal(signed.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        Map<String, List<String>> form = Map.of("Extra", List.of("a", "a"), "MessageSid", List.of("SM1"));

        assertThat(verifier.isValid(url, form, signature, TOKEN)).isTrue();
    }

    @Test
    void refusesAChangedAddedOrRemovedParameter() {
        Map<String, List<String>> changed = new HashMap<>(FORM);
        changed.put("From", List.of("+14158675300"));
        Map<String, List<String>> added = new HashMap<>(FORM);
        added.put("Body", List.of("STOP"));
        Map<String, List<String>> removed = new HashMap<>(FORM);
        removed.remove("Digits");

        assertThat(List.of(changed, added, removed))
                .noneMatch(form -> verifier.isValid(URL, form, SIGNATURE, TOKEN));
    }
}
