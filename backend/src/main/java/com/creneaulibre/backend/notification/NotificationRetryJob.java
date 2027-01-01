package com.creneaulibre.backend.notification;

import java.time.Clock;
import java.util.List;
import java.util.Set;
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
     *
     * <p>A message that already waits in that queue is not claimed yet, so its row is still due. It is skipped, and more
     * rows are read instead: it would otherwise take several places, and hide the next ones. Once a thread has taken it,
     * its claim hides it ({@link NotificationOutbox#findDue}).
     */
    public void dispatchDue() {
        int limit = Math.min(BATCH_SIZE, submitter.remainingCapacity() / 2);
        if (limit == 0) {
            return;
        }
        Set<Long> waiting = submitter.waiting();
        List<QueuedNotification> due = outbox.findDue(clock.instant(), limit + waiting.size());
        // Again, for those of new offers, submitted before the rows were read.
        waiting.addAll(submitter.waiting());
        int submitted = 0;
        for (QueuedNotification notification : due) {
            if (waiting.contains(notification.outboxId())) {
                continue;
            }
            if (submitted++ == limit) {
                return;
            }
            if (!submitter.submit(notification)) {
                // Full, because of new offers meanwhile, or shutting down: the next ones would be refused as well.
                return;
            }
        }
    }
}
