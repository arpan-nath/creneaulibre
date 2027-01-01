package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.NotificationOutbox.UnresolvedDelivery;
import com.creneaulibre.backend.notification.TwilioMessageStatusClient.MessageStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Safety net of the Twilio delivery status callbacks, which Twilio does not retry by default after a 5xx, and which can
 * arrive before the SID is stored. Reads from Twilio the status of the SMS rows that are still without a final status,
 * and applies it through {@link TwilioDeliveryRecorder}, the same monotonic path as the callbacks, alerts included.
 *
 * <p>Bounded: at most {@link #BATCH_SIZE} rows per run, each checked at most once every {@link #MIN_CHECK_INTERVAL}.
 * A row accepted less than {@link #MIN_AGE} ago is left to the callbacks. After the end of the offer plus
 * {@link #GIVE_UP_AFTER_OFFER_END}, a row still without a final status is marked ({@code delivery_unresolved_at}) and
 * counted, so that it is not checked for ever. A Twilio error is retried silently at a later run. Logs ids and counts
 * only.
 */
@Component
public class DeliveryReconciliationJob {

    private static final Logger log = LoggerFactory.getLogger(DeliveryReconciliationJob.class);

    static final Duration MIN_AGE = Duration.ofMinutes(2);
    static final Duration GIVE_UP_AFTER_OFFER_END = Duration.ofMinutes(15);
    static final Duration MIN_CHECK_INTERVAL = Duration.ofMinutes(1);
    static final int BATCH_SIZE = 20;

    private static final Pattern SAFE_ERROR_CODE = Pattern.compile("^[0-9]{1,8}$");

    private final NotificationOutbox outbox;
    private final TwilioDeliveryRecorder recorder;
    private final TwilioMessageStatusClient twilio;
    private final Clock clock;
    private final AtomicLong unresolved = new AtomicLong();
    /** Last check of each row by this instance: a row is asked to Twilio at most once every MIN_CHECK_INTERVAL. */
    private final Map<Long, Instant> lastChecks = new ConcurrentHashMap<>();

    DeliveryReconciliationJob(NotificationOutbox outbox, TwilioDeliveryRecorder recorder,
            Optional<TwilioMessageStatusClient> twilio, Clock clock) {
        this.outbox = outbox;
        this.recorder = recorder;
        this.twilio = twilio.orElse(null);
        this.clock = clock;
    }

    /** @return the number of rows whose status moved forward */
    public int reconcileDue() {
        if (twilio == null) {
            return 0;
        }
        Instant now = clock.instant();
        List<UnresolvedDelivery> rows = outbox.findDeliveriesToReconcile(now.minus(MIN_AGE), BATCH_SIZE);
        lastChecks.keySet().removeIf(id -> rows.stream().noneMatch(row -> row.id() == id)
                && lastChecks.get(id).plus(GIVE_UP_AFTER_OFFER_END.multipliedBy(4)).isBefore(now));
        int applied = 0;
        for (UnresolvedDelivery row : rows) {
            Instant last = lastChecks.get(row.id());
            if (last != null && last.plus(MIN_CHECK_INTERVAL).isAfter(now)) {
                continue;
            }
            lastChecks.put(row.id(), now);
            try {
                if (reconcile(row, now)) {
                    applied++;
                }
            } catch (RuntimeException e) {
                // Tried again at a later run. Only the class: a message could quote a value.
                log.warn("DELIVERY_RECONCILIATION_ERROR outboxId={} cause={}", row.id(), e.getClass().getSimpleName());
            }
        }
        return applied;
    }

    private boolean reconcile(UnresolvedDelivery row, Instant now) {
        if (row.offerEndsAt() != null && now.isAfter(row.offerEndsAt().plus(GIVE_UP_AFTER_OFFER_END))) {
            if (outbox.markDeliveryUnresolved(row.id(), now)) {
                log.warn("DELIVERY_STATUS_UNRESOLVED outboxId={} unresolvedCount={}", row.id(),
                        unresolved.incrementAndGet());
            }
            return false;
        }
        Optional<MessageStatus> fetched = twilio.fetch(row.providerMessageId());
        outbox.markDeliveryChecked(row.id(), now);
        if (fetched.isEmpty()) {
            return false;
        }
        Optional<DeliveryStatus> status = DeliveryStatus.fromTwilio(fetched.get().status());
        if (status.isEmpty()) {
            return false;
        }
        String errorCode = status.get().isFailure() && fetched.get().errorCode() != null
                && SAFE_ERROR_CODE.matcher(fetched.get().errorCode()).matches() ? fetched.get().errorCode() : null;
        boolean moved = recorder.record(row.providerMessageId(), status.get(), errorCode).applied();
        if (TwilioDeliveryStatusService.CARRIER_OPT_OUT.equals(errorCode)) {
            recorder.recordCarrierOptOut(row.providerMessageId());
        }
        return moved;
    }

    /** Rows given up without a final status, since the start. */
    public long unresolvedCount() {
        return unresolved.get();
    }
}
