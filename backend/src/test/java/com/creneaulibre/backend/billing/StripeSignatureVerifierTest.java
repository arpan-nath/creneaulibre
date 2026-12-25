package com.creneaulibre.backend.billing;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class StripeSignatureVerifierTest {

    private static final String SECRET = "whsec_test";
    private static final byte[] PAYLOAD = "{\"id\": \"evt_1\", \"nom\": \"é\"}".getBytes(StandardCharsets.UTF_8);
    private static final long T = NOW.getEpochSecond();

    private final StripeSignatureVerifier verifier =
            new StripeSignatureVerifier(Clock.fixed(NOW, ZoneOffset.UTC));

    /** Computed independently: printf '%s' '1700000000.{}' | openssl dgst -sha256 -hmac whsec_test */
    @Test
    void matchesAReferenceSignature() {
        assertThat(StripeSignatures.sign(SECRET, 1_700_000_000L, "{}".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("35495024f4ef3f94e5a93e22221544c4b75e9a42300cd965ab81cb85cd994e91");
    }

    @Test
    void acceptsAValidSignature() {
        assertThat(verify(header(T, SECRET))).isTrue();
        assertThat(verify("t=" + T + ", v0=abc, v1=" + StripeSignatures.sign(SECRET, T, PAYLOAD))).isTrue();
    }

    /** Stripe sends one v1 per active secret while a secret is being rolled. */
    @Test
    void acceptsAnyOfSeveralSignatures() {
        String good = StripeSignatures.sign(SECRET, T, PAYLOAD);
        String bad = StripeSignatures.sign("whsec_ancien", T, PAYLOAD);

        assertThat(verify("t=" + T + ",v1=" + bad + ",v1=" + good)).isTrue();
        assertThat(verify("t=" + T + ",v1=" + good + ",v1=" + bad)).isTrue();
        assertThat(verify("t=" + T + ",v1=pas-de-l-hexa,v1=" + good)).isTrue();
        assertThat(verify("t=" + T + ",v1=" + bad + ",v1=" + bad)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(longs = {-300, -1, 0, 1, 300})
    void toleratesFiveMinutes(long offset) {
        assertThat(verify(header(T + offset, SECRET))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(longs = {-301, 301, -86_400})
    void refusesAnExpiredOrFutureTimestamp(long offset) {
        assertThat(verify(header(T + offset, SECRET))).isFalse();
    }

    @Test
    void refusesAnotherSecretPayloadOrTimestamp() {
        assertThat(verify(header(T, "whsec_autre"))).isFalse();
        assertThat(verifier.isValid("{}".getBytes(StandardCharsets.UTF_8), header(T, SECRET), SECRET)).isFalse();
        // The timestamp is signed: refreshing it does not revive an old request.
        assertThat(verify("t=" + T + ",v1=" + StripeSignatures.sign(SECRET, T - 1000, PAYLOAD))).isFalse();
        // Only the v1 scheme is trusted.
        assertThat(verify("t=" + T + ",v0=" + StripeSignatures.sign(SECRET, T, PAYLOAD))).isFalse();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "abc", "t=,v1=", "t=abc,v1=00", "t=1800014400", "v1=00", ",,,", "=", "t=1800014400,v1=",
            "t=99999999999999999999999,v1=00", "t=-9223372036854775808,v1=00"})
    void refusesAMalformedHeader(String header) {
        assertThat(verify(header)).isFalse();
    }

    private boolean verify(String header) {
        return verifier.isValid(PAYLOAD, header, SECRET);
    }

    private static String header(long timestamp, String secret) {
        return StripeSignatures.header(secret, timestamp, PAYLOAD);
    }
}
