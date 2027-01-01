package com.creneaulibre.backend.notification;

import java.time.Clock;
import org.springframework.stereotype.Component;

/**
 * Sends the messages of the outbox that are due: retries, and those that a restart or a full queue left there. Scheduled
 * by NotificationRetrySchedulingConfig. Several instances can run it at once (see {@link NotificationOutbox#claim}).
 */
@Component
public class NotificationRetryJob {

    /** Per run. The others wait for the next one: the queue of the executor is also used by the new offers. */
    private static final int BATCH_SIZE = 200;

    private final NotificationOutbox outbox;
    private final OfferNotificationListener submitter;
    private final Clock clock;

    NotificationRetryJob(NotificationOutbox outbox, OfferNotificationListener submitter, Clock clock) {
        this.outbox = outbox;
        this.submitter = submitter;
        this.clock = clock;
    }

    /** The messages are sent by the notification executor: a slow provider must not delay the other scheduled tasks. */
    public void dispatchDue() {
        for (QueuedNotification notification : outbox.findDue(clock.instant(), BATCH_SIZE)) {
            if (!submitter.submit(notification)) {
                // Full: the next ones would be refused as well.
                return;
            }
        }
    }
}
