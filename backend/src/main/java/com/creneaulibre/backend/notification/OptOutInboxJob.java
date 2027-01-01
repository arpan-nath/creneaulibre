package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.config.ConnectionFailures;
import com.creneaulibre.backend.config.WrappedErrors;
import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.consent.InboundOptOut;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.consent.InboundOptOuts.Overdue;
import com.creneaulibre.backend.consent.OptOutTimeoutException;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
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

    /** Same. As an ERROR, requests are still not applied after a while, whatever the reason; as a WARN, one was put off. */
    static final String OPT_OUT_DELAYED = "OPT_OUT_DELAYED";

    /** Per run, at most. The scheduler has a single thread, which the other tasks need too. */
    private static final int BATCH_SIZE = 200;
    private static final Duration MAX_RUN = Duration.ofSeconds(5);

    private final InboundOptOuts inbox;
    private final ContactOptOuts optOuts;
    private final OpsAlertService alerts;
    private final OptOutInboxProperties settings;
    private final Clock clock;

    /** Id of the last request tried, if the run stopped there; otherwise 0. */
    private volatile long resumeAfter;
    /** When the late requests of each channel were last reported. */
    private final Map<Channel, Instant> reportedAt = new ConcurrentHashMap<>();

    OptOutInboxJob(InboundOptOuts inbox, ContactOptOuts optOuts, OpsAlertService alerts,
            OptOutInboxProperties settings, Clock clock) {
        this.inbox = inbox;
        this.optOuts = optOuts;
        this.alerts = alerts;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * One contact after the other, and for each one all its requests in order, until one cannot be applied. A run that
     * stops before the last contact is continued by the next one: otherwise, contacts that each wait for a lock would
     * always take the whole run, and the others would never have their turn.
     */
    public void applyDue() {
        // First: whatever fails below must not hide it.
        reportDelayed();
        long start = System.nanoTime();
        List<Long> contacts = nextContacts();
        long last = 0;
        for (long first : contacts) {
            Optional<Long> next = Optional.of(first);
            while (next.isPresent()) {
                if (System.nanoTime() - start > MAX_RUN.toNanos()) {
                    return;
                }
                resumeAfter = first;
                next = claimAndApply(next.get());
            }
            last = first;
        }
        resumeAfter = contacts.size() == BATCH_SIZE ? last : 0;
    }

    /** Those after the last one tried, then from the beginning. */
    private List<Long> nextContacts() {
        Instant now = clock.instant();
        Set<Long> ids = new LinkedHashSet<>(inbox.findDue(now, resumeAfter, BATCH_SIZE));
        if (resumeAfter > 0 && ids.size() < BATCH_SIZE) {
            inbox.findDue(now, 0, BATCH_SIZE - ids.size()).forEach(ids::add);
        }
        return List.copyOf(ids);
    }

    /** @return the next request of the same contact, if this one is over */
    private Optional<Long> claimAndApply(long id) {
        Instant now = clock.instant();
        return inbox.claim(id, now, now.plus(settings.claimLease()))
                .filter(this::apply).flatMap(inbox::nextOfSameContact);
    }

    /** Only counts: an administrator has to find out why (docs/DEPLOYMENT.md). Each instance reports on its own. */
    private void reportDelayed() {
        Instant now = clock.instant();
        Map<Channel, List<Overdue>> delayed = inbox.findReceivedBefore(now.minus(settings.alertAfter())).stream()
                .collect(Collectors.groupingBy(overdue -> channelOf(overdue.type())));
        reportedAt.keySet().retainAll(delayed.keySet());
        delayed.forEach((channel, requests) -> {
            Instant reported = reportedAt.get(channel);
            if (reported != null && now.isBefore(reported.plus(settings.alertAfter()))) {
                return;
            }
            reportedAt.put(channel, now);
            log.error("{} channel={} count={} oldestId={}: not applied after {}", OPT_OUT_DELAYED, channel,
                    requests.stream().mapToInt(Overdue::count).sum(),
                    requests.stream().mapToLong(Overdue::oldestId).min().orElseThrow(), settings.alertAfter());
            alerts.recordFailure(channel, OPT_OUT_DELAYED);
        });
    }

    private static Channel channelOf(InboundOptOut.Type type) {
        return type.channel() == ContactChannel.SMS ? Channel.SMS : Channel.EMAIL;
    }

    /** The safety net of {@link InboundOptOuts#delete}: no contact is kept longer, even if the application stopped. */
    public void purgeProcessed() {
        int deleted = inbox.deleteProcessedBefore(clock.instant().minus(settings.retention()));
        if (deleted > 0) {
            log.warn("{} opt-out requests were applied, but had not been deleted at once", deleted);
        }
    }

    /** @return whether the request is over */
    private boolean apply(InboundOptOut request) {
        if (request.type() == InboundOptOut.Type.UNKNOWN) {
            // Not processed, and never deleted here: kept for inspection. Claimed until the end of the lease, so that it is
            // not reported at each run. The stored value is not logged: it could contain anything.
            log.error("{} id={}: unknown type, kept for inspection", OPT_OUT_NOT_APPLIED, request.id());
            alerts.recordFailure(request.clinicId() != null ? Channel.EMAIL : Channel.SMS, OPT_OUT_NOT_APPLIED);
            return false;
        }
        OptionalInt changed;
        try {
            changed = optOuts.tryApply(request);
        } catch (OptOutTimeoutException e) {
            log.warn("{} id={} type={}", OPT_OUT_DELAYED, request.id(), request.type());
            inbox.release(request);
            return false;
        } catch (RuntimeException e) {
            WrappedErrors.throwIfError(e);
            if (ConnectionFailures.isConnectionFailure(e)) {
                // The next ones would fail as well. ScheduledTaskErrorConfig logs it, and the task runs again.
                throw e;
            }
            // Claimed until the end of the lease, then tried again. The next contacts must not wait for this one.
            log.error("{} id={} type={} {}", OPT_OUT_NOT_APPLIED, request.id(), request.type(),
                    e.getClass().getSimpleName());
            alerts.recordFailure(channelOf(request.type()), OPT_OUT_NOT_APPLIED);
            return false;
        }
        if (changed.isEmpty()) {
            // Expected while a message is being sent to the contact.
            inbox.release(request);
            return false;
        }
        logIfAny(request, changed.getAsInt());
        inbox.delete(request);
        return true;
    }

    /** A number that is on no list is none of our business: not even its existence is logged. */
    private static void logIfAny(InboundOptOut request, int entries) {
        if (entries > 0) {
            log.info("{}: {} waitlist entries updated", switch (request.type()) {
                case STOP -> "SMS opt-out received";
                case START -> "SMS opt-in received";
                case CARRIER_21610 -> "SMS opt-out reported by Twilio";
                case UNSUBSCRIBE -> "Email unsubscription received";
                case UNKNOWN -> throw new IllegalStateException("Unknown type");
            }, entries);
        }
    }
}
