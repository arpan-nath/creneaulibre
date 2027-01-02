package com.creneaulibre.backend.consent;

import com.creneaulibre.backend.config.WrappedErrors;
import com.creneaulibre.backend.consent.InboundOptOut.Type;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.ContactNormalizer;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The opt-outs and opt-ins received and not applied yet (inbound_opt_outs). Receiving one only adds a row: it waits for no
 * lock, and so for no message, however many are being sent to the contact. From then on, {@link #pendingOptOut} blocks
 * the messages, and {@link ContactOptOuts#tryApply} changes the entries as soon as it can.
 *
 * <p>The rows hold a phone number or an email: nothing here may log them, and they are deleted once applied.
 */
@Component
public class InboundOptOuts {

    private static final String COLUMNS = "id, type, contact_key, clinic_id, entry_id, received_at, claimed_until";

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final PlatformTransactionManager transactionManager;
    private final TransactionTemplate newTransaction;

    public InboundOptOuts(JdbcTemplate jdbc, Clock clock, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.transactionManager = transactionManager;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // No gap lock on MySQL: an INSERT never waits for the task that applies the rows.
        this.newTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /**
     * Records a request about a phone number. Committed on return. An invalid number is ignored: no message can be sent to
     * it.
     *
     * @param entryId the entry whose SMS received the error 21610; otherwise null
     * @throws OptOutTimeoutException if the database was too busy until the deadline
     * @throws OptOutNotRecordedException after another failure of the database
     */
    public void recordSms(Type type, String phone, Long entryId) {
        recordSms(type, phone, entryId, OptOutDeadline.start());
    }

    public void recordSms(Type type, String phone, Long entryId, OptOutDeadline deadline) {
        // Once, whatever the number of attempts: it gives the order.
        Instant receivedAt = clock.instant();
        String key = ContactNormalizer.phone(phone);
        if (key != null) {
            record(type, key, null, entryId, receivedAt, deadline);
        }
    }

    /**
     * Records the unsubscription of an email from a clinic; of this entry only if it has no valid email.
     *
     * @throws OptOutTimeoutException if the database was too busy until the deadline, or if it is already too late
     * @throws OptOutNotRecordedException after another failure of the database
     */
    public void recordUnsubscription(Long entryId, Long clinicId, String email, OptOutDeadline deadline) {
        record(Type.UNSUBSCRIBE, ContactNormalizer.email(email), clinicId, entryId, clock.instant(), deadline);
    }

    private void record(Type type, String key, Long clinicId, Long entryId, Instant receivedAt, OptOutDeadline deadline) {
        within(deadline, () -> jdbc.update("""
                INSERT INTO inbound_opt_outs (type, contact_key, clinic_id, entry_id, received_at)
                VALUES (?, ?, ?, ?, ?)""", type.name(), key, clinicId, entryId, column(receivedAt)));
    }

    /**
     * Runs a short work in its own transaction, whose statements end at the deadline, and tries again until then. For what
     * records an opt-out, and what has to be read before, such as the entry of an unsubscribe link.
     *
     * @throws OptOutTimeoutException if the database was too busy until the deadline
     * @throws OptOutNotRecordedException after another failure of the database
     */
    public <T> T within(OptOutDeadline deadline, Supplier<T> work) {
        try {
            return OptOutRetries.retried(deadline, () -> {
                TransactionTemplate transaction = new TransactionTemplate(transactionManager, newTransaction);
                transaction.setTimeout(deadline.statementSeconds());
                return transaction.execute(status -> work.get());
            });
        } catch (OptOutTimeoutException e) {
            throw e;
        } catch (RuntimeException e) {
            WrappedErrors.throwIfError(e);
            throw OptOutNotRecordedException.isFromTheDatabase(e) ? new OptOutNotRecordedException(e) : e;
        }
    }

    /**
     * The opt-out that blocks this contact although it is not applied yet: the first one that no START follows. The next
     * ones would change nothing. Read in the current transaction.
     *
     * @param clinicId only used for an email
     * @param normalized canonical form of the contact
     */
    Optional<InboundOptOut> pendingOptOut(ContactChannel channel, Long clinicId, String normalized) {
        InboundOptOut blocking = null;
        Instant latest = null;
        for (InboundOptOut request : pending(channel, clinicId, normalized)) {
            if (request.type() == Type.UNKNOWN) {
                // Nothing that follows can cancel what is not understood.
                return Optional.of(request);
            }
            if (request.type() == Type.START) {
                // As once they are applied: only a START strictly later than the last opt-out cancels it.
                if (channel == ContactChannel.SMS && blocking != null && request.receivedAt().compareTo(latest) > 0) {
                    blocking = null;
                }
            } else {
                if (blocking == null) {
                    blocking = request;
                }
                if (latest == null || request.receivedAt().isAfter(latest)) {
                    latest = request.receivedAt();
                }
            }
        }
        return Optional.ofNullable(blocking);
    }

    /** What became of an unsubscription that is not applied to the entry. */
    public enum PendingUnsubscription {
        /** Not received. */
        NONE,
        /** Received, and about to be applied. */
        RECEIVED,
        /** Received, but it waits behind a request of an unknown type, which an administrator has to look at. */
        BLOCKED
    }

    /**
     * About this entry, or its email in the same clinic. An unknown request is not an unsubscription: it blocks the emails,
     * but the patient must not be told that they are unsubscribed.
     */
    public PendingUnsubscription pendingUnsubscription(Long entryId, Long clinicId, String email) {
        String key = ContactNormalizer.email(email);
        if (key == null) {
            // Without a contact, the requests do not wait for each other (see isNext).
            return jdbc.queryForList("SELECT id FROM inbound_opt_outs WHERE contact_key IS NULL AND entry_id = ? "
                    + "AND type = ? AND processed_at IS NULL", Long.class, entryId, Type.UNSUBSCRIBE.name()).isEmpty()
                    ? PendingUnsubscription.NONE : PendingUnsubscription.RECEIVED;
        }
        boolean blocked = false;
        for (InboundOptOut request : pending(ContactChannel.EMAIL, clinicId, key)) {
            if (request.type() == Type.UNSUBSCRIBE) {
                return blocked ? PendingUnsubscription.BLOCKED : PendingUnsubscription.RECEIVED;
            }
            blocked |= request.type() == Type.UNKNOWN;
        }
        return PendingUnsubscription.NONE;
    }

    /** In the order in which they must be applied. Compared in Java as well: the collation of MySQL ignores accents. */
    private List<InboundOptOut> pending(ContactChannel channel, Long clinicId, String normalized) {
        return jdbc.query("SELECT " + COLUMNS + " FROM inbound_opt_outs WHERE contact_key = ? AND processed_at IS NULL "
                        + "ORDER BY received_at, id", (rs, row) -> read(rs), normalized).stream()
                .filter(request -> normalized.equals(request.contactKey())
                        && (request.type() == Type.UNKNOWN || request.type().channel() == channel)
                        && (channel == ContactChannel.SMS || isAboutClinic(request, clinicId)))
                .toList();
    }

    /**
     * For an email. An unknown request without a clinic could be about any of them: when in doubt, it blocks them all. An
     * SMS opt-out, known or not, is always about all the clinics.
     */
    private static boolean isAboutClinic(InboundOptOut request, Long clinicId) {
        return Objects.equals(clinicId, request.clinicId())
                || request.type() == Type.UNKNOWN && request.clinicId() == null;
    }

    /**
     * The next request of each contact, if it can be claimed now: the later ones of the same contact could not be applied
     * before it, and would only hide the other contacts.
     *
     * <p>Same contact as in {@link #pending}: the same email in another clinic is not, nor one that the collation of MySQL
     * finds equal, hence the binary comparison. The other one, useless by itself, uses the index. A request without a
     * clinic is about all of them: an SMS, or an unknown type.
     *
     * @param afterId only the requests with a higher id, in the order of the ids: so that the caller can go round
     */
    public List<Long> findDue(Instant now, long afterId, int limit) {
        return newTransaction.execute(status -> jdbc.queryForList("""
                SELECT r.id FROM inbound_opt_outs r
                WHERE r.processed_at IS NULL AND r.id > ? AND (r.claimed_until IS NULL OR r.claimed_until < ?)
                    AND NOT EXISTS (
                        SELECT 1 FROM inbound_opt_outs e
                        WHERE e.contact_key = r.contact_key
                            AND CAST(e.contact_key AS BINARY(1020)) = CAST(r.contact_key AS BINARY(1020))
                            AND (e.clinic_id = r.clinic_id OR e.clinic_id IS NULL OR r.clinic_id IS NULL)
                            AND e.processed_at IS NULL
                            AND (e.received_at < r.received_at OR (e.received_at = r.received_at AND e.id < r.id)))
                ORDER BY r.id LIMIT ?""", Long.class, afterId, column(now), limit));
    }

    /** The request to apply after this one, which is over. Empty if there is none, or without a contact to compare. */
    public Optional<Long> nextOfSameContact(InboundOptOut processed) {
        return processed.contactKey() == null ? Optional.empty() : newTransaction.execute(status -> pending(
                processed.type().channel(), processed.clinicId(), processed.contactKey()).stream()
                .map(InboundOptOut::id).findFirst());
    }

    /** @param oldestId of the requests of this channel */
    public record Overdue(ContactChannel channel, int count, long oldestId) {
    }

    /**
     * Claimed or not, by channel, and never with their contacts. The channel is that of the contact, as in
     * {@link InboundOptOut#isAboutEmail}: an unknown type does not tell it.
     */
    public List<Overdue> findReceivedBefore(Instant limit) {
        return newTransaction.execute(status -> jdbc.query("""
                SELECT about_email, COUNT(*) AS requests, MIN(id) AS oldest
                FROM (SELECT id, CASE WHEN contact_key IS NULL OR contact_key LIKE '%@%' THEN 1 ELSE 0 END AS about_email
                    FROM inbound_opt_outs WHERE processed_at IS NULL AND received_at < ?) late
                GROUP BY about_email ORDER BY about_email""",
                (rs, row) -> new Overdue(rs.getInt("about_email") == 1 ? ContactChannel.EMAIL : ContactChannel.SMS,
                        rs.getInt("requests"), rs.getLong("oldest")),
                column(limit)));
    }

    /** Atomic: of all the instances that try, a single one gets the row. Another one can take it over after the lease. */
    public Optional<InboundOptOut> claim(long id, Instant now, Instant until) {
        return newTransaction.execute(status -> jdbc.update("""
                UPDATE inbound_opt_outs SET claimed_until = ?
                WHERE id = ? AND processed_at IS NULL AND (claimed_until IS NULL OR claimed_until < ?)""",
                column(until), id, column(now)) == 0 ? Optional.empty()
                : Optional.of(jdbc.queryForObject("SELECT " + COLUMNS + " FROM inbound_opt_outs WHERE id = ?",
                        (rs, row) -> read(rs), id)));
    }

    /** So that it can be claimed again at once, rather than at the end of the lease. */
    public void release(InboundOptOut claimed) {
        newTransaction.executeWithoutResult(status -> jdbc.update(
                "UPDATE inbound_opt_outs SET claimed_until = NULL WHERE id = ? AND claimed_until = ?",
                claimed.id(), column(claimed.claimedUntil())));
    }

    /**
     * Whether every earlier request of the same contact is over. Only certain under the lock of the contact, which whoever
     * applies one of them holds.
     */
    boolean isNext(InboundOptOut claimed) {
        if (claimed.contactKey() == null) {
            return true;
        }
        List<InboundOptOut> pending = pending(claimed.type().channel(), claimed.clinicId(), claimed.contactKey());
        return !pending.isEmpty() && pending.getFirst().id() == claimed.id();
    }

    /** In the transaction that changes the entries: both are committed, or neither. */
    void markProcessed(InboundOptOut claimed) {
        if (jdbc.update("UPDATE inbound_opt_outs SET processed_at = ? "
                        + "WHERE id = ? AND processed_at IS NULL AND claimed_until = ?",
                column(clock.instant()), claimed.id(), column(claimed.claimedUntil())) != 1) {
            throw new IllegalStateException("The claim of an opt-out was lost");
        }
    }

    /** Once it is applied: the contact is no longer needed. */
    public void delete(InboundOptOut processed) {
        newTransaction.executeWithoutResult(status -> jdbc.update(
                "DELETE FROM inbound_opt_outs WHERE id = ? AND processed_at IS NOT NULL", processed.id()));
    }

    /**
     * Only finds something if the application stopped, or lost the database, between the commit and {@link #delete}. What is
     * not applied is never deleted.
     */
    public int deleteProcessedBefore(Instant limit) {
        return newTransaction.execute(status -> jdbc.update(
                "DELETE FROM inbound_opt_outs WHERE processed_at < ?", column(limit)));
    }

    private static InboundOptOut read(ResultSet rs) throws SQLException {
        LocalDateTime claimedUntil = rs.getObject("claimed_until", LocalDateTime.class);
        return new InboundOptOut(rs.getLong("id"), Type.of(rs.getString("type")), rs.getString("contact_key"),
                rs.getObject("clinic_id", Long.class), rs.getObject("entry_id", Long.class),
                rs.getObject("received_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                claimedUntil == null ? null : claimedUntil.toInstant(ZoneOffset.UTC));
    }

    /** With the precision of the columns: MySQL would round, and the claim would not recognize its own row. */
    private static LocalDateTime column(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
    }
}
