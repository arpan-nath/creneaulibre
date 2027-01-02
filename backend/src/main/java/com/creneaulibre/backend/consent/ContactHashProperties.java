package com.creneaulibre.backend.consent;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for {@link ContactHasher}. An invalid or missing key stops the application at startup.
 *
 * @param key base64-encoded HMAC-SHA256 key (CONTACT_HASH_KEY), at least 32 decoded bytes (256 bits)
 */
@ConfigurationProperties("app.contact-hash")
public record ContactHashProperties(String key) {

    public ContactHashProperties {
        ContactHasher.decodeKey(key);
    }

    /** Decoded key bytes. Never log. */
    public byte[] decodedKey() {
        return ContactHasher.decodeKey(key);
    }

    /** Never log the key. */
    @Override
    public String toString() {
        return "ContactHashProperties[configured]";
    }
}
