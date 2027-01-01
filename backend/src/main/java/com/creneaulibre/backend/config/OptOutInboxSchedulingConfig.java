package com.creneaulibre.backend.config;

import com.creneaulibre.backend.notification.OptOutInboxJob;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Apart from NotificationRetrySchedulingConfig: stopping the retries must not stop the opt-outs. An exception is logged by
 * ScheduledTaskErrorConfig, and does not prevent the next run; an Error shuts the application down.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.opt-out-inbox.enabled", matchIfMissing = true)
class OptOutInboxSchedulingConfig {

    private final OptOutInboxJob inbox;

    OptOutInboxSchedulingConfig(OptOutInboxJob inbox) {
        this.inbox = inbox;
    }

    @Scheduled(fixedDelayString = "${app.opt-out-inbox.poll-interval}")
    void applyDue() {
        inbox.applyDue();
    }

    /** Apart, so that a request that cannot be applied does not prevent it. */
    @Scheduled(fixedDelayString = "${app.opt-out-inbox.purge-interval}")
    void purgeProcessed() {
        inbox.purgeProcessed();
    }
}
