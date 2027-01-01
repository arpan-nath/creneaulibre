package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.config.ConnectionFailures;
import com.creneaulibre.backend.config.WrappedErrors;
import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.consent.InboundOptOut;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.consent.OptOutTimeoutException;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.OptionalInt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Applies the opt-outs and opt-ins of the inbox to the waitlist entries, without any limit of attempts, then deletes them.
 * Scheduled by OptOutInboxSchedulingConfig. Several instances can run it at once: each request is claimed, and those of a
 * contact are applied in order, under its lock ({@link ContactOptOuts#tryApply}).
 *
 * <p>Nothing depends on its speed for the patient: a request blocks the messages as soon as it is in the inbox.
 *
 * <p>Logs the id of the request in the inbox, never its contact.
 */
@Component
public class OptOutInboxJob {

    private static final Logger log = LoggerFactory.getLogger(OptOutInboxJob.class);

    /** In the logs and in the grouped alert. */
    static final String OPT_OUT_NOT_APPLIED = "OPT_OUT_NOT_APPLIED";

    /** Per run, at most. The scheduler has a single thread, which the other tasks need too. */
    private static final int BATCH_SIZE = 200;
    private static final Duration MAX_RUN = Duration.ofSeconds(5);

    private final InboundOptOuts inbox;
    private final ContactOptOuts optOuts;
    private final OpsAlertService alerts;
    private final OptOutInboxProperties settings;
    private final Clock clock;

    OptOutInboxJob(InboundOptOuts inbox, ContactOptOuts optOuts, OpsAlertService alerts,
            OptOutInboxProperties settings, Clock clock) {
        this.inbox = inbox;
        this.optOuts = optOuts;
        this.alerts = alerts;
        this.settings = settings;
        this.clock = clock;
    }

    public void applyDue() {
        long start = System.nanoTime();
        for (long id : inbox.findDue(clock.instant(), BATCH_SIZE)) {
            if (System.nanoTime() - start > MAX_RUN.toNanos()) {
                return;
            }
            Instant now = clock.instant();
            inbox.claim(id, now, now.plus(settings.claimLease())).ifPresent(this::apply);
        }
    }

    /** The safety net of {@link InboundOptOuts#delete}: no contact is kept longer, even if the application stopped. */
    public void purgeProcessed() {
        int deleted = inbox.deleteProcessedBefore(clock.instant().minus(settings.retention()));
        if (deleted > 0) {
            log.warn("{} opt-out requests were applied, but had not been deleted at once", deleted);
        }
    }

    private void apply(InboundOptOut request) {
        OptionalInt changed;
        try {
            changed = optOuts.tryApply(request);
        } catch (OptOutTimeoutException e) {
            log.warn("OPT_OUT_DELAYED id={} type={}", request.id(), request.type());
            inbox.release(request);
            return;
        } catch (RuntimeException e) {
            WrappedErrors.throwIfError(e);
            if (ConnectionFailures.isConnectionFailure(e)) {
                // The next ones would fail as well. ScheduledTaskErrorConfig logs it, and the task runs again.
                throw e;
            }
            // Claimed until the end of the lease, then tried again. The next contacts must not wait for this one.
            log.error("{} id={} type={} {}", OPT_OUT_NOT_APPLIED, request.id(), request.type(),
                    e.getClass().getSimpleName());
            alerts.recordFailure(request.type().channel() == ContactChannel.SMS ? Channel.SMS : Channel.EMAIL,
                    OPT_OUT_NOT_APPLIED);
            return;
        }
        if (changed.isEmpty()) {
            // Expected while a message is being sent to the contact.
            inbox.release(request);
            return;
        }
        logIfAny(request, changed.getAsInt());
        inbox.delete(request);
    }

    /** A number that is on no list is none of our business: not even its existence is logged. */
    private static void logIfAny(InboundOptOut request, int entries) {
        if (entries > 0) {
            log.info("{}: {} waitlist entries updated", switch (request.type()) {
                case STOP -> "SMS opt-out received";
                case START -> "SMS opt-in received";
                case CARRIER_21610 -> "SMS opt-out reported by Twilio";
                case UNSUBSCRIBE -> "Email unsubscription received";
            }, entries);
        }
    }
}
