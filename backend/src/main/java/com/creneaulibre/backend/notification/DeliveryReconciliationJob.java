package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.NotificationOutbox.UnresolvedDelivery;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.notification.TwilioMessageStatusClient.Fetch;
import com.creneaulibre.backend.notification.TwilioMessageStatusClient.MessageStatus;
import com.creneaulibre.backend.notification.TwilioMessageStatusClient.Outcome;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Safety net of the Twilio delivery status callbacks. Reads from Twilio the status of the SMS rows that are still
 * without a final status, and applies it through {@link TwilioDeliveryRecorder}, the same monotonic path as the
 * callbacks, alerts included.
 *
 * <p>Bounded: at most {@link #BATCH_SIZE} rows per run, each checked at most once every {@link #MIN_CHECK_INTERVAL},
 * and a pass stops after {@link #PASS_BUDGET}, or at the first timeout or 429. A row is claimed with a lease, so that
 * two instances do not ask about the same SID. A row accepted less than {@link #MIN_AGE} ago is left to the callbacks.
 * After the end of the offer plus {@link #GIVE_UP_AFTER_OFFER_END}, or {@link #GIVE_UP_AFTER_ACCEPTANCE} after the
 * acceptance when the offer has no end, a last GET is made; if there is still no final status, the row is marked and
 * the grouped alert {@code DELIVERY_STATUS_UNRESOLVED} is raised. Logs ids, outcomes and counts only.
 */
@Component
public class DeliveryReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(DeliveryReconciliationJob.class);

    static final Duration MIN_AGE = Duration.ofMinutes(2);
    static final Duration GIVE_UP_AFTER_OFFER_END = Duration.ofMinutes(15);
    static final Duration GIVE_UP_AFTER_ACCEPTANCE = Duration.ofMinutes(45);
    static final Duration MIN_CHECK_INTERVAL = Duration.ofMinutes(1);
    static final Duration LEASE = Duration.ofSeconds(30);
    static final Duration PASS_BUDGET = Duration.ofSeconds(20);
    static final int BATCH_SIZE = 20;

    static final String UNRESOLVED = "DELIVERY_STATUS_UNRESOLVED";
    static final String UNAUTHORIZED = "TWILIO_401";

    private static final Pattern SAFE_ERROR_CODE = Pattern.compile("^[0-9]{1,8}$");

    private final NotificationOutbox outbox;
    private final TwilioDeliveryRecorder recorder;
    private final OpsAlertService alerts;
    private final TwilioMessageStatusClient twilio;
    private final Clock clock;
    /** PASS_BUDGET; shorter in the tests of a slow client. */
    Duration passBudget = PASS_BUDGET;

    DeliveryReconciliationJob(NotificationOutbox outbox, TwilioDeliveryRecorder recorder, OpsAlertService alerts,
            Optional<TwilioMessageStatusClient> twilio, Clock clock) {
        this.outbox = outbox;
        this.recorder = recorder;
        this.alerts = alerts;
        this.twilio = twilio.orElse(null);
        this.clock = clock;
    }

    /** @return the number of rows whose status moved forward */
    public int reconcileDue() {
        if (twilio == null) {
            return 0;
        }
        Instant now = clock.instant();
        long started = System.nanoTime();
        List<UnresolvedDelivery> rows = outbox.findDeliveriesToReconcile(now.minus(MIN_AGE), BATCH_SIZE);
        int applied = 0;
        for (UnresolvedDelivery row : rows) {
            if (remaining(started).isZero()) {
                log.info("DELIVERY_RECONCILIATION_BUDGET_REACHED");
                break;
            }
            if (!outbox.claimDeliveryCheck(row.id(), now, now.plus(LEASE), now.minus(MIN_CHECK_INTERVAL))) {
                continue;
            }
            try {
                Step step = reconcile(row, now, started);
                if (step == Step.APPLIED) {
                    applied++;
                }
                if (step == Step.STOP) {
                    break;
                }
            } catch (RuntimeException e) {
                log.warn("DELIVERY_RECONCILIATION_ERROR outboxId={} cause={}", row.id(), e.getClass().getSimpleName());
            } finally {
                outbox.releaseDeliveryCheck(row.id());
            }
        }
        return applied;
    }

    private enum Step { CONTINUE, APPLIED, STOP }

    private Duration remaining(long started) {
        // Leave a little time to return from an interrupted GET and release the lease.
        Duration margin = passBudget.dividedBy(100);
        Duration left = passBudget.minus(margin).minusNanos(System.nanoTime() - started);
        return left.isNegative() ? Duration.ZERO : left;
    }

    private Step reconcile(UnresolvedDelivery row, Instant now, long started) {
        boolean givingUp = pastDeadline(row, now);
        // Claiming the row took some time: check again right before the GET.
        Duration remaining = remaining(started);
        if (remaining.isZero()) {
            log.info("DELIVERY_RECONCILIATION_BUDGET_REACHED");
            outbox.undoDeliveryCheck(row.id(), now);
            return Step.STOP;
        }
        Fetch fetched = twilio.fetch(row.providerMessageId(), remaining);
        if (fetched.outcome() == Outcome.TIMEOUT || fetched.outcome() == Outcome.RATE_LIMITED) {
            log.warn("DELIVERY_RECONCILIATION_STOPPED outboxId={} outcome={}", row.id(), fetched.outcome());
            return Step.STOP;
        }
        if (fetched.outcome() == Outcome.UNAUTHORIZED) {
            log.error("DELIVERY_RECONCILIATION_UNAUTHORIZED outboxId={}", row.id());
            alerts.recordFailure(Channel.SMS, UNAUTHORIZED);
            return Step.STOP;
        }
        if (fetched.outcome() != Outcome.OK) {
            log.warn("DELIVERY_RECONCILIATION_TWILIO outboxId={} outcome={}", row.id(), fetched.outcome());
            if (givingUp && fetched.outcome() == Outcome.NOT_FOUND) {
                giveUp(row, now);
            }
            return Step.CONTINUE;
        }
        MessageStatus message = fetched.message();
        Optional<DeliveryStatus> status = DeliveryStatus.fromTwilio(message.status());
        if (status.isPresent() && isFinal(status.get())) {
            String errorCode = status.get().isFailure() && message.errorCode() != null
                    && SAFE_ERROR_CODE.matcher(message.errorCode()).matches() ? message.errorCode() : null;
            Instant deliveredAt = status.get() == DeliveryStatus.DELIVERED ? message.dateUpdated() : null;
            boolean moved = recorder.record(row.providerMessageId(), status.get(), errorCode, deliveredAt).applied();
            return moved ? Step.APPLIED : Step.CONTINUE;
        }
        if (status.isPresent()) {
            recorder.record(row.providerMessageId(), status.get(), null);
        }
        if (givingUp) {
            giveUp(row, now);
        }
        return Step.CONTINUE;
    }

    private static boolean isFinal(DeliveryStatus status) {
        return status == DeliveryStatus.DELIVERED || status.isFailure();
    }

    private boolean pastDeadline(UnresolvedDelivery row, Instant now) {
        Instant limit = row.offerEndsAt() != null
                ? row.offerEndsAt().plus(GIVE_UP_AFTER_OFFER_END)
                : row.acceptedAt().plus(GIVE_UP_AFTER_ACCEPTANCE);
        return now.isAfter(limit);
    }

    private void giveUp(UnresolvedDelivery row, Instant now) {
        if (outbox.markDeliveryUnresolved(row.id(), now)) {
            log.warn("{} outboxId={}", UNRESOLVED, row.id());
            alerts.recordFailure(Channel.SMS, UNRESOLVED);
        }
    }
}
