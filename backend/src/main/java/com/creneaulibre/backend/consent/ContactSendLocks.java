package com.creneaulibre.backend.consent;

import com.creneaulibre.backend.domain.ContactChannel;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * One row to lock for each contact (contact_send_locks): a sending and an opt-out of the same contact go one after the
 * other, without locking anything that a claim needs.
 *
 * <p><b>Order of the locks</b>, which makes a deadlock impossible (ContactLockTest):
 * <ul>
 * <li>a sending only takes the lock of its contact;
 * <li>an opt-out or an opt-in takes the lock of the contact, then waitlist_entries by increasing id;
 * <li>a claim, a cancellation or the expiration takes slots, slot_offers, then waitlist_entries, never a contact.
 * </ul>
 * Nobody ever takes two contacts, nor a contact after anything else.
 */
@Component
class ContactSendLocks {

    private final JdbcTemplate jdbc;

    ContactSendLocks(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Same scope as an opt-out: a phone in all the clinics, an email in one of them. Never log it: whoever has a phone
     * number can compute its hash, and even find the number by trying them all.
     *
     * @param clinicId only used for an email
     * @param normalized canonical form of the contact
     */
    static String hashOf(ContactChannel channel, Long clinicId, String normalized) {
        String contact = switch (channel) {
            case SMS -> "SMS:" + normalized;
            case EMAIL -> "EMAIL:" + clinicId + ":" + normalized;
        };
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(contact.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    /**
     * To be committed before {@link #acquire}, in another transaction that locks nothing else. In the same one, two
     * threads could deadlock on MySQL: INSERT IGNORE takes a shared lock on a row that exists, and each would then wait
     * for the other to get the exclusive one. Not even tried if the row is there, since it would wait for a sending.
     */
    void createIfAbsent(String hash) {
        if (jdbc.queryForList("SELECT contact_hash FROM contact_send_locks WHERE contact_hash = ?", String.class, hash)
                .isEmpty()) {
            jdbc.update("INSERT IGNORE INTO contact_send_locks (contact_hash) VALUES (?)", hash);
        }
    }

    /** Waits for the other transactions on this contact; held until the end of the current one. */
    void acquire(String hash) {
        List<String> locked = jdbc.queryForList(
                "SELECT contact_hash FROM contact_send_locks WHERE contact_hash = ? FOR UPDATE", String.class, hash);
        if (locked.size() != 1) {
            // Without the row, nothing is locked.
            throw new IllegalStateException("No lock for this contact");
        }
    }
}
