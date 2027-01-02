package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.config.StackTraces;
import com.creneaulibre.backend.config.WrappedErrors;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.notification.NotificationOutbox.Claim;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.service.PublicLinks;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Makes one attempt to send a message of the outbox, whether it is the first one or not: claims the row, checks again
 * that the offer is still worth announcing, goes through the consent gate, then stores what became of it.
 *
 * <p>An Error is not caught: it shuts the application down, and the row stays claimed until its lease is over.
 */
@Component
public class NotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

    private static final String CLINIC_MISMATCH = "CLINIC_MISMATCH";
    private static final String OFFER_EXPIRED = "OFFER_EXPIRED";

    /**
     * Of Twilio for its webhook, and of the frontend for the unsubscribe link. Receiving an opt-out no longer waits for a
     * message, but applying it still does: until then, the clinic does not see it.
     */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    /** innodb_lock_wait_timeout, by default: MySQL then refuses another message that waits for the same contact. */
    private static final Duration LOCK_WAIT_TIMEOUT = Duration.ofSeconds(50);

    /**
     * How long what became of a message may be written again, when there is no connection to do it. Longer than one wait
     * for a connection, and short enough not to keep the thread from the other messages.
     */
    static final Duration WRITE_RETRY_WINDOW = Duration.ofSeconds(10);

    private static final Duration WRITE_RETRY_PAUSE = Duration.ofMillis(250);

    /**
     * No write is tried again this long before the end of the lease. Longer than a wait for a connection
     * (spring.datasource.hikari.connection-timeout), so that the write itself comes before the end.
     */
    static final Duration LEASE_MARGIN = Duration.ofSeconds(5);

    /** The patient had replied STOP: recorded as an opt-out, and nothing for the administrators to fix. */
    private static final String TWILIO_OPTED_OUT = "TWILIO_21610";

    /**
     * @param notification null if it is no longer wanted
     * @param refusal why it is no longer wanted, as a code; otherwise null
     * @param expired still wanted, but the offer ended before the message could leave
     * @param deadline the message is useless from then on
     */
    private record Plan(OfferNotification notification, String refusal, boolean expired, Instant deadline) {

        static Plan refused(String code) {
            return new Plan(null, code, false, null);
        }
    }

    private final NotificationOutbox outbox;
    private final SlotOfferRepository offers;
    private final PublicLinks links;
    private final ConsentGatedNotificationSender gate;
    private final RetryProperties retry;
    private final RetryBackoff backoff;
    private final OpsAlertService alerts;
    private final Clock clock;
    private final TransactionTemplate freshRead;

    NotificationDispatcher(NotificationOutbox outbox, SlotOfferRepository offers, PublicLinks links,
            ConsentGatedNotificationSender gate, RetryProperties retry, NotificationProperties notifications,
            RetryBackoff backoff, OpsAlertService alerts, Clock clock, PlatformTransactionManager transactionManager) {
        Duration call = notifications.connectTimeout().plus(notifications.readTimeout());
        requireShorter(call, LOCK_WAIT_TIMEOUT, "50 seconds, the innodb_lock_wait_timeout of MySQL: another message "
                + "to the same contact would fail");
        requireShorter(call, REQUEST_TIMEOUT, "15 seconds, the timeout of Twilio on its webhook: a STOP is only "
                + "applied once the message being sent to the same phone is over");
        // Nothing else is covered: waiting for a database connection or for another message to the same patient, reading
        // the offer and the consent, recording the SMS, or a pause of the JVM. If the lease ends because of them, no
        // message is received twice. Before start(), the claim is lost and nothing is sent. After it, the next worker
        // finds SEND_STARTED: it gives up, or sends again only what the provider deduplicates. The price is a false
        // AMBIGUOUS failure (docs/decisions.md).
        requireShorter(call, retry.claimLease(), "app.notification.retry.claim-lease: a message being sent would be "
                + "taken over, and could be reported as failed");
        this.outbox = outbox;
        this.offers = offers;
        this.links = links;
        this.gate = gate;
        this.retry = retry;
        this.backoff = backoff;
        this.alerts = alerts;
        this.clock = clock;
        // Always a new one: its persistence context holds no entity read earlier.
        this.freshRead = new TransactionTemplate(transactionManager);
        this.freshRead.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.freshRead.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.freshRead.setReadOnly(true);
    }

    private static void requireShorter(Duration call, Duration limit, String reason) {
        if (call.compareTo(limit) >= 0) {
            throw new IllegalArgumentException("app.notifications.connect-timeout and read-timeout together must be "
                    + "shorter than " + reason);
        }
    }

    /** Does nothing if the message is not due, is over, or is being sent by another thread or instance. */
    void dispatch(long outboxId) {
        Instant now = clock.instant();
        outbox.claim(outboxId, now, now.plus(retry.claimLease())).ifPresent(this::dispatch);
    }

    private void dispatch(Claim claim) {
        if (claim.interrupted() && !gate.deduplicatesRetries(claim.channel())) {
            // Same choice as for a provider that does not answer: nothing would recognize a second message.
            fail(claim, claim.attempts(), DeliveryResult.ambiguous("SEND_INTERRUPTED_AMBIGUOUS"));
            return;
        }
        if (claim.attempts() >= retry.maxAttempts()) {
            // Only after interruptions: otherwise, the last attempt closes the row.
            fail(claim, claim.attempts(), DeliveryResult.permanent("SEND_INTERRUPTED"));
            return;
        }
        Plan plan = freshRead.execute(status -> plan(claim));
        if (plan.refusal() != null) {
            cancel(claim, plan.refusal());
            return;
        }
        if (plan.expired()) {
            // First the consent: nobody was to tell anything to a patient who opted out.
            gate.refusalOf(plan.notification()).ifPresentOrElse(
                    refusal -> cancel(claim, refusal),
                    // Nobody told the patient in time, whatever the reason: not a silent cancellation.
                    () -> fail(claim, claim.attempts(), DeliveryResult.permanent(OFFER_EXPIRED)));
            return;
        }
        if (!outbox.start(claim, clock.instant())) {
            logLostClaim(claim);
            return;
        }
        DeliveryResult result = send(claim, plan.notification());
        try {
            finish(claim, result, plan.deadline());
        } catch (CannotCreateTransactionException e) {
            // The row still says SEND_STARTED: it is taken over at the end of the lease, as after a restart.
            log.error("NOTIFICATION_RESULT_NOT_RECORDED {} outcome={}",
                    describe(claim, claim.attempts() + 1, result.errorCode()), result.outcome());
            throw e;
        }
    }

    /**
     * The state of the offer may have changed since the message was created, or since the previous attempt. Read without
     * any lock, in a transaction of its own, then again in that of the gate, once it is the turn of the message.
     */
    private Plan plan(Claim claim) {
        SlotOffer offer = offers.findForDelivery(claim.offerId()).orElse(null);
        if (offer == null) {
            return Plan.refused("OFFER_NOT_FOUND");
        }
        Slot slot = offer.getSlot();
        Long clinicId = slot.getClinic().getId();
        if (clinicId != claim.clinicId() || !clinicId.equals(offer.getWaitlistEntry().getClinic().getId())) {
            return Plan.refused(CLINIC_MISMATCH);
        }
        // Read after the claim and the offer, which may both have waited for the database.
        Instant now = clock.instant();
        // The expiration task may have closed the offer already. It is also closed when the patient leaves the waitlist.
        boolean expired = offer.isDueAt(now) && (offer.getStatus() == OfferStatus.PENDING
                || offer.getStatus() == OfferStatus.EXPIRED && !offer.getWaitlistEntry().isClosed());
        if (offer.getStatus() != OfferStatus.PENDING && !expired) {
            return Plan.refused("OFFER_NOT_PENDING");
        }
        if (slot.getStatus() != SlotStatus.OPEN) {
            return Plan.refused("SLOT_NOT_OPEN");
        }
        if (slot.hasStartedAt(now)) {
            return Plan.refused("SLOT_STARTED");
        }
        // The creation date as well, in case the ids start again from 1 in a new database with the same Resend account.
        String key = "outbox-" + claim.id() + "-" + claim.createdAt().getEpochSecond();
        Instant deadline = slot.getStartsAt().isBefore(offer.getExpiresAt())
                ? slot.getStartsAt() : offer.getExpiresAt();
        return new Plan(OfferNotification.of(claim.channel(), offer, links, key), null, expired, deadline);
    }

    private Optional<String> offerRefusal(Claim claim) {
        Plan plan = plan(claim);
        return plan.expired() ? Optional.of(OFFER_EXPIRED) : Optional.ofNullable(plan.refusal());
    }

    private DeliveryResult send(Claim claim, OfferNotification notification) {
        try {
            return gate.send(notification, () -> offerRefusal(claim));
        } catch (Exception e) {
            // Not a failure known to the senders: the message may have left.
            log.error("Échec d'envoi {}{}", claim.channel(), StackTraces.withoutMessages(e));
            return gate.deduplicatesRetries(claim.channel())
                    ? DeliveryResult.retryable("UNEXPECTED_ERROR")
                    : DeliveryResult.ambiguous("UNEXPECTED_ERROR_AMBIGUOUS");
        }
    }

    private void finish(Claim claim, DeliveryResult result, Instant deadline) {
        // Read again: the provider may have been slow.
        Instant now = clock.instant();
        int attempts = claim.attempts() + 1;
        switch (result.outcome()) {
            case SENT -> {
                if (!written(claim, () -> outbox.sent(claim, attempts, result.providerMessageId(), clock.instant()))) {
                    logLostClaim(claim);
                }
            }
            case REFUSED -> cancel(claim, result.errorCode());
            case PERMANENT, AMBIGUOUS -> fail(claim, attempts, result);
            case RETRYABLE -> backoff.nextAttempt(attempts, result.retryAfter(), now, deadline).ifPresentOrElse(
                    next -> {
                        if (written(claim,
                                () -> outbox.retryAt(claim, attempts, next, result.errorCode(), clock.instant()))) {
                            log.warn("NOTIFICATION_RETRY_SCHEDULED {} nextAttemptAt={}",
                                    describe(claim, attempts, result.errorCode()), next);
                        } else {
                            logLostClaim(claim);
                        }
                    },
                    () -> fail(claim, attempts, result));
        }
    }

    /**
     * Writes again for a while if no connection is free. Otherwise the row would stay SEND_STARTED, and end as
     * SEND_INTERRUPTED_AMBIGUOUS although the result is known: an SMS that certainly did not leave would never be sent.
     *
     * <p>Only if the transaction could not begin: after any other failure, the row may have been written, and a second
     * write would look like a lost claim. Never near the end of the lease, after which the row may belong to another
     * worker; the update checks it as well (claimed_until).
     *
     * @return false if the claim was lost
     */
    private boolean written(Claim claim, BooleanSupplier update) {
        long start = System.nanoTime();
        while (true) {
            try {
                return update.getAsBoolean();
            } catch (CannotCreateTransactionException e) {
                WrappedErrors.throwIfError(e);
                boolean late = System.nanoTime() - start + WRITE_RETRY_PAUSE.toNanos() > WRITE_RETRY_WINDOW.toNanos();
                if (late || !clock.instant().plus(WRITE_RETRY_PAUSE).plus(LEASE_MARGIN).isBefore(claim.until())) {
                    throw e;
                }
                try {
                    Thread.sleep(WRITE_RETRY_PAUSE);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    private void cancel(Claim claim, String reason) {
        if (!written(claim, () -> outbox.cancelled(claim, reason, clock.instant()))) {
            logLostClaim(claim);
        } else if (reason.equals(CLINIC_MISMATCH)) {
            // Never expected, unlike the others.
            log.error("NOTIFICATION_CANCELLED {}", describe(claim, claim.attempts(), reason));
        } else if (reason.equals(OFFER_EXPIRED)) {
            // While the message waited for another one to the same contact. Nobody told the patient in time: logged and
            // alerted like an offer that had expired before.
            log.error("NOTIFICATION_DELIVERY_FAILED {}", describe(claim, claim.attempts(), reason));
            alerts.recordFailure(claim.channel(), reason);
        } else {
            log.warn("NOTIFICATION_CANCELLED {}", describe(claim, claim.attempts(), reason));
        }
    }

    private void fail(Claim claim, int attempts, DeliveryResult result) {
        if (!written(claim, () -> outbox.failed(claim, attempts, result.errorCode(), clock.instant()))) {
            logLostClaim(claim);
            return;
        }
        log.error("NOTIFICATION_DELIVERY_FAILED {}{}", describe(claim, attempts, result.errorCode()),
                result.outcome() == DeliveryResult.Outcome.AMBIGUOUS
                        ? " : the message may have been delivered. Not sent again, to avoid a duplicate" : "");
        if (!TWILIO_OPTED_OUT.equals(result.errorCode())) {
            alerts.recordFailure(claim.channel(), result.errorCode());
        }
    }

    /** Another thread took the row over after the end of the lease, or the offer was deleted. */
    private static void logLostClaim(Claim claim) {
        log.warn("NOTIFICATION_CLAIM_LOST {}", describe(claim, claim.attempts(), "CLAIM_LOST"));
    }

    /** Only ids and codes: nothing else may be logged about a message. */
    private static String describe(Claim claim, int attempts, String errorCode) {
        return "outboxId=" + claim.id() + " offerId=" + claim.offerId() + " clinicId=" + claim.clinicId()
                + " channel=" + claim.channel() + " attemptCount=" + attempts + " errorCode=" + errorCode;
    }
}
