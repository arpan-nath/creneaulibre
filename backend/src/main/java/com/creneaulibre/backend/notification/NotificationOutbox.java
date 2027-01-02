package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Messages to send (notification_outbox), without any patient data. A row goes from PENDING to SENT, FAILED or
 * CANCELLED, and never leaves these.
 *
 * <p>Whoever works on a row first claims it until an instant, which also identifies the claim: once another thread has
 * taken the row over, the updates of the previous one change nothing. The instants are truncated to the second, like the
 * columns.
 */
@Component
public class NotificationOutbox {

    /**
     * Code of a row while its message is handed to the provider. If a claim that is over still has it, the application
     * stopped meanwhile, and the message may have left.
     */
    static final String SEND_STARTED = "SEND_STARTED";

    /** @param attempts already started */
    record Claim(long id, long offerId, long clinicId, Channel channel, int attempts, boolean interrupted,
            Instant createdAt, Instant until) {
    }

    /** Result of applying a provider delivery status callback to an outbox row. */
    /**
     * @param found a row has this provider message id
     * @param applied the status moved forward
     */
    public record StatusUpdate(boolean found, boolean applied, long outboxId, long offerId, long clinicId) {
        static final StatusUpdate NOT_APPLIED = new StatusUpdate(false, false, 0, 0, 0);
    }

    /** An SMS accepted by Twilio, without a final delivery status yet, for the reconciliation. */
    public record UnresolvedDelivery(long id, String providerMessageId, Instant acceptedAt, Instant offerEndsAt) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate newTransaction;

    NotificationOutbox(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        // Always a new one: right after a commit, Spring still shows the previous one, where nothing is committed any more.
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.newTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** In the transaction that creates the offer. */
    @Transactional(propagation = Propagation.MANDATORY)
    public QueuedNotification add(SlotOffer offer, Channel channel, Instant now) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        LocalDateTime at = column(now);
        jdbc.update(connection -> {
            PreparedStatement insert = connection.prepareStatement("""
                    INSERT INTO notification_outbox
                        (offer_id, clinic_id, channel, status, next_attempt_at, created_at, updated_at)
                    VALUES (?, ?, ?, 'PENDING', ?, ?, ?)""", new String[] {"id"});
            insert.setLong(1, offer.getId());
            insert.setLong(2, offer.getSlot().getClinic().getId());
            insert.setString(3, channel.name());
            insert.setObject(4, at);
            insert.setObject(5, columnMicros(now));
            insert.setObject(6, at);
            return insert;
        }, key);
        return new QueuedNotification(key.getKey().longValue(), channel);
    }

    /** What can be claimed now, the oldest first. */
    List<QueuedNotification> findDue(Instant now, int limit) {
        LocalDateTime at = column(now);
        return newTransaction.execute(status -> jdbc.query("""
                SELECT id, channel FROM notification_outbox
                WHERE status = 'PENDING' AND next_attempt_at <= ? AND (claimed_until IS NULL OR claimed_until < ?)
                ORDER BY next_attempt_at, id LIMIT ?""",
                (rs, row) -> new QueuedNotification(rs.getLong("id"), Channel.valueOf(rs.getString("channel"))),
                at, at, limit));
    }

    /** Atomic: of all the threads and instances that try, a single one gets the row. */
    Optional<Claim> claim(long id, Instant now, Instant until) {
        LocalDateTime at = column(now);
        LocalDateTime claimedUntil = column(until);
        return newTransaction.execute(status -> {
            int claimed = jdbc.update("""
                    UPDATE notification_outbox SET claimed_until = ?, updated_at = ?
                    WHERE id = ? AND status = 'PENDING' AND next_attempt_at <= ?
                        AND (claimed_until IS NULL OR claimed_until < ?)""", claimedUntil, at, id, at, at);
            if (claimed != 1) {
                return Optional.empty();
            }
            return Optional.of(jdbc.queryForObject("""
                    SELECT offer_id, clinic_id, channel, attempt_count, last_error_code, created_at
                    FROM notification_outbox WHERE id = ?""",
                    (rs, row) -> new Claim(id, rs.getLong("offer_id"), rs.getLong("clinic_id"),
                            Channel.valueOf(rs.getString("channel")), rs.getInt("attempt_count"),
                            SEND_STARTED.equals(rs.getString("last_error_code")),
                            rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                            claimedUntil.toInstant(ZoneOffset.UTC)), id));
        });
    }

    /** Right before the message is handed to the provider. @return false if the claim was lost: nothing must be sent */
    boolean start(Claim claim, Instant now) {
        return update(claim, "PENDING", claim.attempts() + 1, now, claim.until(), SEND_STARTED, now);
    }

    boolean retryAt(Claim claim, int attempts, Instant next, String errorCode, Instant now) {
        return update(claim, "PENDING", attempts, next, null, errorCode, now);
    }

    boolean sent(Claim claim, int attempts, Instant now) {
        return sent(claim, attempts, null, now);
    }

    boolean sent(Claim claim, int attempts, String providerMessageId, Instant now) {
        return newTransaction.execute(transaction -> jdbc.update("""
                UPDATE notification_outbox
                SET status = 'SENT', attempt_count = ?, next_attempt_at = ?, claimed_until = NULL,
                    last_error_code = NULL, provider_message_id = ?, delivery_status = 'ACCEPTED',
                    provider_accepted_at = ?, updated_at = ?
                WHERE id = ? AND status = 'PENDING' AND claimed_until = ?""",
                attempts, column(now), providerMessageId, columnMicros(now), column(now),
                claim.id(), column(claim.until()))) == 1;
    }

    /**
     * Applies a provider delivery status callback atomically and monotonically:
     * {@code NULL -> ACCEPTED -> SENT -> (DELIVERED | UNDELIVERED | FAILED)}.
     * Unknown SIDs, duplicates, and out-of-order downgrades change nothing and return {@link StatusUpdate#NOT_APPLIED}.
     */
    public StatusUpdate recordDeliveryStatus(
            String providerMessageId, DeliveryStatus nextStatus, String errorCode, Instant now) {
        return recordDeliveryStatus(providerMessageId, nextStatus, errorCode, now, now);
    }

    /**
     * @param deliveredAt instant stored as {@code delivered_at} when the status becomes DELIVERED; the time of the
     *     callback, or {@code date_updated} of Twilio when the reconciliation read the status
     */
    public StatusUpdate recordDeliveryStatus(
            String providerMessageId, DeliveryStatus nextStatus, String errorCode, Instant now, Instant deliveredAt) {
        if (providerMessageId == null || providerMessageId.isBlank() || nextStatus == null) {
            return StatusUpdate.NOT_APPLIED;
        }
        LocalDateTime atSeconds = column(now);
        LocalDateTime atMicros = columnMicros(now);
        LocalDateTime deliveredMicros = columnMicros(deliveredAt == null ? now : deliveredAt);
        return newTransaction.execute(transaction -> {
            int updated = switch (nextStatus) {
                case ACCEPTED -> jdbc.update("""
                        UPDATE notification_outbox
                        SET delivery_status = 'ACCEPTED',
                            provider_accepted_at = COALESCE(provider_accepted_at, ?),
                            updated_at = ?
                        WHERE provider_message_id = ? AND status = 'SENT' AND delivery_status IS NULL""",
                        atMicros, atSeconds, providerMessageId);
                case SENT -> jdbc.update("""
                        UPDATE notification_outbox
                        SET delivery_status = 'SENT', updated_at = ?
                        WHERE provider_message_id = ? AND status = 'SENT'
                          AND (delivery_status IS NULL OR delivery_status = 'ACCEPTED')""",
                        atSeconds, providerMessageId);
                case DELIVERED -> jdbc.update("""
                        UPDATE notification_outbox
                        SET delivery_status = 'DELIVERED', delivered_at = ?, updated_at = ?
                        WHERE provider_message_id = ? AND status = 'SENT'
                          AND (delivery_status IS NULL OR delivery_status IN ('ACCEPTED', 'SENT'))""",
                        deliveredMicros, atSeconds, providerMessageId);
                case UNDELIVERED, FAILED -> jdbc.update("""
                        UPDATE notification_outbox
                        SET delivery_status = ?, delivery_error_code = ?, updated_at = ?
                        WHERE provider_message_id = ? AND status = 'SENT'
                          AND (delivery_status IS NULL OR delivery_status IN ('ACCEPTED', 'SENT'))""",
                        nextStatus.name(), errorCode, atSeconds, providerMessageId);
            };
            List<StatusUpdate> rows = jdbc.query("""
                    SELECT id, offer_id, clinic_id FROM notification_outbox WHERE provider_message_id = ?""",
                    (rs, row) -> new StatusUpdate(true, updated == 1, rs.getLong("id"), rs.getLong("offer_id"),
                            rs.getLong("clinic_id")),
                    providerMessageId);
            return rows.isEmpty() ? StatusUpdate.NOT_APPLIED : rows.getFirst();
        });
    }

    /**
     * SMS rows accepted by Twilio, with a SID, without a final delivery status, accepted before {@code acceptedBefore},
     * and not given up. The least recently checked first, so that a row Twilio cannot answer for does not hold the others.
     */
    public List<UnresolvedDelivery> findDeliveriesToReconcile(Instant acceptedBefore, int limit) {
        return jdbc.query("""
                SELECT o.id, o.provider_message_id, o.provider_accepted_at, so.expires_at
                FROM notification_outbox o
                LEFT JOIN slot_offers so ON so.id = o.offer_id
                WHERE o.channel = 'SMS' AND o.status = 'SENT' AND o.provider_message_id IS NOT NULL
                  AND (o.delivery_status IS NULL OR o.delivery_status IN ('ACCEPTED', 'SENT'))
                  AND o.delivery_unresolved_at IS NULL
                  AND o.provider_accepted_at IS NOT NULL AND o.provider_accepted_at <= ?
                ORDER BY o.delivery_checked_at IS NOT NULL, o.delivery_checked_at, o.provider_accepted_at, o.id
                LIMIT ?""",
                (rs, row) -> {
                    LocalDateTime expires = rs.getObject("expires_at", LocalDateTime.class);
                    return new UnresolvedDelivery(rs.getLong("id"), rs.getString("provider_message_id"),
                            rs.getObject("provider_accepted_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                            expires == null ? null : expires.toInstant(ZoneOffset.UTC));
                },
                columnMicros(acceptedBefore), limit);
    }


    /**
     * Takes the row for this instance until {@code leaseUntil}, if no other instance holds it and it was not checked
     * since {@code checkedBefore}. Atomic: of two instances, only one updates the row.
     *
     * @return true if this instance may ask Twilio about the row
     */
    public boolean claimDeliveryCheck(long id, Instant now, Instant leaseUntil, Instant checkedBefore) {
        return jdbc.update("""
                UPDATE notification_outbox
                SET delivery_claimed_until = ?, delivery_checked_at = ?
                WHERE id = ? AND status = 'SENT' AND delivery_unresolved_at IS NULL
                  AND (delivery_status IS NULL OR delivery_status IN ('ACCEPTED', 'SENT'))
                  AND (delivery_claimed_until IS NULL OR delivery_claimed_until <= ?)
                  AND (delivery_checked_at IS NULL OR delivery_checked_at <= ?)""",
                columnMicros(leaseUntil), columnMicros(now), id, columnMicros(now), columnMicros(checkedBefore)) == 1;
    }

    /** The claim was taken, but the budget ended before asking Twilio: the row is left to the next pass. */
    public void undoDeliveryCheck(long id, Instant claimedAt) {
        jdbc.update("""
                UPDATE notification_outbox SET delivery_checked_at = NULL
                WHERE id = ? AND delivery_checked_at = ?""", id, columnMicros(claimedAt));
    }

    public void releaseDeliveryCheck(long id) {
        jdbc.update("UPDATE notification_outbox SET delivery_claimed_until = NULL WHERE id = ?", id);
    }

    /** SMS rows that the reconciliation gave up, without a final status. */
    public long countUnresolvedDeliveries() {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM notification_outbox
                WHERE channel = 'SMS' AND delivery_unresolved_at IS NOT NULL""", Long.class);
        return count == null ? 0 : count;
    }

    public void markDeliveryChecked(long id, Instant now) {
        jdbc.update("UPDATE notification_outbox SET delivery_checked_at = ? WHERE id = ?", columnMicros(now), id);
    }

    /** @return true if the row was still without a final status and not given up yet */
    public boolean markDeliveryUnresolved(long id, Instant now) {
        return jdbc.update("""
                UPDATE notification_outbox SET delivery_unresolved_at = ?
                WHERE id = ? AND delivery_unresolved_at IS NULL
                  AND (delivery_status IS NULL OR delivery_status IN ('ACCEPTED', 'SENT'))""",
                columnMicros(now), id) == 1;
    }

    /** The terminal status 21610 is written only after the carrier opt-out was recorded. */
    public boolean hasRecordedCarrierOptOut(String providerMessageId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM notification_outbox
                WHERE provider_message_id = ? AND channel = 'SMS'
                  AND delivery_status IN ('UNDELIVERED', 'FAILED') AND delivery_error_code = '21610'""",
                Integer.class, providerMessageId);
        return count != null && count > 0;
    }

    /** The entry and the phone number of the SMS with this SID, to record an opt-out reported by the carrier. */
    public Optional<SmsRecipient> findSmsRecipient(String providerMessageId) {
        List<SmsRecipient> rows = jdbc.query("""
                SELECT so.waitlist_entry_id, w.patient_phone
                FROM notification_outbox o
                JOIN slot_offers so ON so.id = o.offer_id
                JOIN waitlist_entries w ON w.id = so.waitlist_entry_id
                WHERE o.provider_message_id = ? AND o.channel = 'SMS'""",
                (rs, row) -> new SmsRecipient(rs.getLong("waitlist_entry_id"), rs.getString("patient_phone")),
                providerMessageId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    /** Never logged. */
    public record SmsRecipient(long waitlistEntryId, String phone) {
    }

    boolean failed(Claim claim, int attempts, String errorCode, Instant now) {
        return update(claim, "FAILED", attempts, now, null, errorCode, now);
    }

    boolean cancelled(Claim claim, String reason, Instant now) {
        return update(claim, "CANCELLED", claim.attempts(), now, null, reason, now);
    }

    /** @return false if the claim was lost; then nothing changed */
    private boolean update(Claim claim, String status, int attempts, Instant nextAttemptAt, Instant claimedUntil,
            String errorCode, Instant now) {
        return newTransaction.execute(transaction -> jdbc.update("""
                UPDATE notification_outbox SET status = ?, attempt_count = ?, next_attempt_at = ?, claimed_until = ?,
                    last_error_code = ?, updated_at = ?
                WHERE id = ? AND status = 'PENDING' AND claimed_until = ?""",
                status, attempts, column(nextAttemptAt), claimedUntil == null ? null : column(claimedUntil), errorCode,
                column(now), claim.id(), column(claim.until()))) == 1;
    }

    private static LocalDateTime column(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.SECONDS), ZoneOffset.UTC);
    }

    private static LocalDateTime columnMicros(Instant instant) {
        return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
    }
}
