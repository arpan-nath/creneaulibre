package com.creneaulibre.backend.config;

import com.creneaulibre.backend.notification.DeliveryReconciliationJob;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Runs the delivery status reconciliation. The tests call {@link DeliveryReconciliationJob} directly. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.notification.delivery-reconciliation.enabled", matchIfMissing = true)
class DeliveryReconciliationSchedulingConfig {

    private final DeliveryReconciliationJob reconciliation;

    DeliveryReconciliationSchedulingConfig(DeliveryReconciliationJob reconciliation) {
        this.reconciliation = reconciliation;
    }

    @Scheduled(fixedDelayString = "${app.notification.delivery-reconciliation.interval:60s}")
    void reconcile() {
        reconciliation.reconcileDue();
    }
}
