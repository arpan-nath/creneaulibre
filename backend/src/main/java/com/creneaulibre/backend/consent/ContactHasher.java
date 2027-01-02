package com.creneaulibre.backend.consent;

import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.ContactNormalizer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Keyed HMAC-SHA256 of normalized patient contacts for {@code contact_suppressions}. Never logs the key, the hash or
 * the contact.
 */
@Component
public class ContactHasher {

    public static final int MIN_KEY_BYTES = 32;
    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] key;

    public ContactHasher(ContactHashProperties properties) {
        this.key = properties.decodedKey();
    }

    /** Normalizes the contact for the channel and returns its 64-char lowercase hex HMAC-SHA256. */
    public String hash(ContactChannel channel, String contact) {
        String normalized = ContactNormalizer.normalize(channel, contact);
        if (normalized == null) {
            throw new IllegalArgumentException("Invalid contact");
        }
        return hmacHex(key, normalized);
    }

    /** Returns the 64-char lowercase hex HMAC-SHA256 of an already-normalized contact. */
    public String hashNormalized(String normalized) {
        if (normalized == null || normalized.isBlank()) {
            throw new IllegalArgumentException("Invalid contact");
        }
        return hmacHex(key, normalized);
    }

    /**
     * Validates and decodes {@code CONTACT_HASH_KEY}: must be non-blank valid base64 decoding to at least 32 bytes.
     * Never includes the key in the exception message.
     */
    public static byte[] decodeKey(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            throw new IllegalArgumentException("CONTACT_HASH_KEY must be set and decode to at least "
                    + MIN_KEY_BYTES + " bytes (256 bits) of base64, e.g. openssl rand -base64 48");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(base64Key.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("CONTACT_HASH_KEY must be valid base64 decoding to at least "
                    + MIN_KEY_BYTES + " bytes (256 bits)");
        }
        if (decoded.length < MIN_KEY_BYTES) {
            throw new IllegalArgumentException("CONTACT_HASH_KEY must decode to at least "
                    + MIN_KEY_BYTES + " bytes (256 bits)");
        }
        return decoded;
    }

    /** Computes the 64-char lowercase hex HMAC-SHA256 of a normalized contact with the given key bytes. */
    public static String hmacHex(byte[] key, String normalized) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            byte[] digest = mac.doFinal(normalized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is always available", e);
        }
    }
}
