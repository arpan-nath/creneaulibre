package com.creneaulibre.backend.config;

import com.creneaulibre.backend.notification.DeliveryReconciliationJob;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Runs the delivery status reconciliation on its own thread, so that a slow answer of Twilio does not delay the
 * opt-outs or the retries of the sendings, which share the default scheduler.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.notification.delivery-reconciliation.enabled", matchIfMissing = true)
class DeliveryReconciliationSchedulingConfig {

    private final DeliveryReconciliationJob reconciliation;

    DeliveryReconciliationSchedulingConfig(DeliveryReconciliationJob reconciliation) {
        this.reconciliation = reconciliation;
    }

    /**
     * The default scheduler of the other tasks. Declared here because a single TaskScheduler bean would otherwise
     * become the default, and the reconciliation would share its thread with the opt-outs and the retries.
     */
    @Bean(destroyMethod = "shutdown")
    ThreadPoolTaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("scheduling-");
        return scheduler;
    }

    @Bean(destroyMethod = "shutdown")
    ThreadPoolTaskScheduler deliveryReconciliationScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("delivery-reconciliation-");
        scheduler.setWaitForTasksToCompleteOnShutdown(false);
        return scheduler;
    }

    @Scheduled(scheduler = "deliveryReconciliationScheduler",
            fixedDelayString = "${app.notification.delivery-reconciliation.interval:60s}")
    void reconcile() {
        reconciliation.reconcileDue();
    }
}
