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
            insert.setObject(5, at);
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
        return update(claim, "SENT", attempts, now, null, null, now);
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
}
