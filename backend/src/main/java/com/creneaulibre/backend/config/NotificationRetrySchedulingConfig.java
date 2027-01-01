package com.creneaulibre.backend.config;

import com.creneaulibre.backend.notification.NotificationRetryJob;
import com.creneaulibre.backend.notification.OpsAlertService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Enables scheduling by itself, like the other tasks. An exception is logged by ScheduledTaskErrorConfig, and does not
 * prevent the next run; an Error shuts the application down.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.notification.retry.enabled", matchIfMissing = true)
class NotificationRetrySchedulingConfig {

    private final NotificationRetryJob retries;
    private final OpsAlertService alerts;

    NotificationRetrySchedulingConfig(NotificationRetryJob retries, OpsAlertService alerts) {
        this.retries = retries;
        this.alerts = alerts;
    }

    @Scheduled(fixedDelayString = "${app.notification.retry.poll-interval}")
    void dispatchDue() {
        retries.dispatchDue();
    }

    /** Apart, so that a failure of the retries does not prevent the alert. */
    @Scheduled(fixedDelayString = "${app.notification.retry.poll-interval}")
    void alertOps() {
        alerts.sendIfDue();
    }
}
