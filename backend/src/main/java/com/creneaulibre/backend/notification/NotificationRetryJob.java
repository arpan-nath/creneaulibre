package com.creneaulibre.backend.notification;

import java.time.Clock;
import org.springframework.stereotype.Component;

/**
 * Sends the messages of the outbox that are due: retries, and those that a restart or a full queue left there. Scheduled
 * by NotificationRetrySchedulingConfig. Several instances can run it at once (see {@link NotificationOutbox#claim}).
 */
@Component
public class NotificationRetryJob {

    /** Per run, at most. The others wait for the next one. */
    private static final int BATCH_SIZE = 200;

    private final NotificationOutbox outbox;
    private final OfferNotificationListener submitter;
    private final Clock clock;

    NotificationRetryJob(NotificationOutbox outbox, OfferNotificationListener submitter, Clock clock) {
        this.outbox = outbox;
        this.submitter = submitter;
        this.clock = clock;
    }

    /**
     * The messages are sent by the notification executor: a slow provider must not delay the other scheduled tasks. They
     * take half of the free places of its queue at most, so that the job never fills it: the new offers use it too.
     */
    public void dispatchDue() {
        int limit = Math.min(BATCH_SIZE, submitter.remainingCapacity() / 2);
        if (limit == 0) {
            return;
        }
        for (QueuedNotification notification : outbox.findDue(clock.instant(), limit)) {
            if (!submitter.submit(notification)) {
                // Full, because of new offers meanwhile, or shutting down: the next ones would be refused as well.
                return;
            }
        }
    }
}
