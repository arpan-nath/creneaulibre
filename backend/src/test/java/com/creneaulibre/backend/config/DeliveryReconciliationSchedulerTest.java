
package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** MAJ-2: the reconciliation has its own scheduler of one thread. */
class DeliveryReconciliationSchedulerTest {

    @Test
    void reconciliationUsesItsOwnSingleThreadScheduler() throws Exception {
        Method reconcile = DeliveryReconciliationSchedulingConfig.class.getDeclaredMethod("reconcile");
        Scheduled scheduled = reconcile.getAnnotation(Scheduled.class);
        assertThat(scheduled.scheduler()).isEqualTo("deliveryReconciliationScheduler");

        ThreadPoolTaskScheduler scheduler = new DeliveryReconciliationSchedulingConfig(null)
                .deliveryReconciliationScheduler();
        scheduler.initialize();
        try {
            assertThat(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(1);
            assertThat(scheduler.getThreadNamePrefix()).isEqualTo("delivery-reconciliation-");
        } finally {
            scheduler.shutdown();
        }
    }
}
