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
    private final java.util.List<org.springframework.boot.task.ThreadPoolTaskSchedulerCustomizer> customizers;

    DeliveryReconciliationSchedulingConfig(DeliveryReconciliationJob reconciliation,
            org.springframework.beans.factory.ObjectProvider<org.springframework.boot.task.ThreadPoolTaskSchedulerCustomizer> customizers) {
        this.reconciliation = reconciliation;
        this.customizers = customizers.orderedStream().toList();
    }

    /**
     * The default scheduler of the other tasks. Declared here because a single TaskScheduler bean would otherwise
     * become the default, and the reconciliation would share its thread with the opt-outs and the retries. Built by
     * Spring Boot, as without this configuration, so that its error handler still logs no personal data.
     */
    @Bean
    org.springframework.scheduling.TaskScheduler taskScheduler(
            org.springframework.beans.factory.ObjectProvider<org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder> threads,
            org.springframework.beans.factory.ObjectProvider<org.springframework.boot.task.SimpleAsyncTaskSchedulerBuilder> virtual) {
        var virtualBuilder = virtual.getIfAvailable();
        return virtualBuilder != null ? virtualBuilder.build() : threads.getObject().build();
    }

    @Bean(destroyMethod = "shutdown")
    ThreadPoolTaskScheduler deliveryReconciliationScheduler() {
        return new org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder()
                .poolSize(1)
                .threadNamePrefix("delivery-reconciliation-")
                .awaitTermination(false)
                .customizers(customizers)
                .build();
    }

    @Scheduled(scheduler = "deliveryReconciliationScheduler",
            fixedDelayString = "${app.notification.delivery-reconciliation.interval:60s}")
    void reconcile() {
        reconciliation.reconcileDue();
    }
}
