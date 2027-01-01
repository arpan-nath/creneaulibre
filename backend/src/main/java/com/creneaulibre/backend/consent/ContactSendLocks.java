package com.creneaulibre.backend.consent;

import com.creneaulibre.backend.domain.ContactChannel;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.TreeSet;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The lock of a contact: a sending and an opt-out of the same contact go one after the other, without locking anything
 * that a claim needs. It is one of a fixed number of rows (contact_send_locks), all created by the migration V9, chosen
 * from the contact in memory. The table therefore holds nothing about the patients, and never grows. Contacts that share
 * a stripe only wait for each other.
 *
 * <p>Never store nor log the stripe of a contact: it comes from a phone number or an email.
 *
 * <p><b>Order of the locks</b>, which makes a deadlock impossible (ContactLockTest, ContactSendLocksTest):
 * <ul>
 * <li>a sending only takes the lock of its contact;
 * <li>applying an opt-out or an opt-in takes the lock of the contact, then waitlist_entries by increasing id;
 * <li>receiving one only adds a row to inbound_opt_outs, and takes none of them;
 * <li>a claim, a cancellation or the expiration takes slots, slot_offers, then waitlist_entries, never a contact.
 * </ul>
 * Several stripes are taken in a single call of {@link #acquire}, by increasing number, and never after anything else.
 */
@Component
class ContactSendLocks {

    /**
     * The number of rows created by V9. Two versions of the application with another number, or another
     * {@link #stripeOf}, would not exclude each other while both run.
     */
    static final int STRIPES = 4096;

    private final JdbcTemplate jdbc;

    ContactSendLocks(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The only place that chooses a stripe, for the sendings and the opt-outs alike. Same scope as an opt-out: a phone in
     * all the clinics, an email in one of them.
     *
     * @param clinicId only used for an email
     * @param normalized canonical form of the contact
     */
    static int stripeOf(ContactChannel channel, Long clinicId, String normalized) {
        String contact = switch (channel) {
            case SMS -> "SMS:" + normalized;
            case EMAIL -> "EMAIL:" + clinicId + ":" + normalized;
        };
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(contact.getBytes(StandardCharsets.UTF_8));
            return Integer.remainderUnsigned(ByteBuffer.wrap(hash).getInt(), STRIPES);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    /**
     * Waits for the other transactions on these stripes; held until the end of the current one. One query for each: in a
     * single one, the database would choose the order.
     */
    void acquire(Collection<Integer> stripes) {
        for (Integer stripe : new TreeSet<>(stripes)) {
            if (jdbc.queryForList("SELECT stripe FROM contact_send_locks WHERE stripe = ? FOR UPDATE",
                    Integer.class, stripe).size() != 1) {
                // Without the row, nothing is locked.
                throw new IllegalStateException("No lock for this contact");
            }
        }
    }

    /**
     * Same as {@link #acquire}, without waiting: if another transaction has one of them, the caller must end its own and
     * try again later, rather than keep a connection meanwhile.
     *
     * @return false if they are not all held
     */
    boolean tryAcquire(Collection<Integer> stripes) {
        for (Integer stripe : new TreeSet<>(stripes)) {
            if (jdbc.queryForList("SELECT stripe FROM contact_send_locks WHERE stripe = ? FOR UPDATE SKIP LOCKED",
                    Integer.class, stripe).isEmpty()) {
                if (jdbc.queryForList("SELECT stripe FROM contact_send_locks WHERE stripe = ?",
                        Integer.class, stripe).isEmpty()) {
                    throw new IllegalStateException("No lock for this contact");
                }
                return false;
            }
        }
        return true;
    }
}
