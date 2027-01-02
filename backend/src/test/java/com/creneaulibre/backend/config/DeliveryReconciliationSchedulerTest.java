
package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;


import com.creneaulibre.backend.notification.DeliveryReconciliationJob;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** MAJ-2: the reconciliation has its own scheduler of one thread. */
@ExtendWith(OutputCaptureExtension.class)
class DeliveryReconciliationSchedulerTest {

    @Test
    void reconciliationUsesItsOwnSingleThreadScheduler() throws Exception {
        Method reconcile = DeliveryReconciliationSchedulingConfig.class.getDeclaredMethod("reconcile");
        Scheduled scheduled = reconcile.getAnnotation(Scheduled.class);
        assertThat(scheduled.scheduler()).isEqualTo("deliveryReconciliationScheduler");

        ThreadPoolTaskScheduler scheduler = new DeliveryReconciliationSchedulingConfig(null,
                new org.springframework.beans.factory.support.StaticListableBeanFactory()
                        .getBeanProvider(org.springframework.boot.task.ThreadPoolTaskSchedulerCustomizer.class))
                .deliveryReconciliationScheduler();
        scheduler.initialize();
        try {
            assertThat(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(1);
            assertThat(scheduler.getThreadNamePrefix()).isEqualTo("delivery-reconciliation-");
        } finally {
            scheduler.shutdown();
        }
    }

    /** Both schedulers keep the error handler of the application: no personal data, and an Error stops the application. */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"taskScheduler", "deliveryReconciliationScheduler"})
    void bothSchedulersKeepTheErrorHandlerOfTheApplication(String name, CapturedOutput output) {
        FatalErrorShutdown fatalErrors = org.mockito.Mockito.mock(FatalErrorShutdown.class);
        Error error = new NoClassDefFoundError("Refused: Marie, +15145550199");
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
                .withBean(DeliveryReconciliationJob.class, () -> org.mockito.Mockito.mock(DeliveryReconciliationJob.class))
                .withBean(FatalErrorShutdown.class, () -> fatalErrors)
                .withUserConfiguration(ScheduledTaskErrorConfig.class, DeliveryReconciliationSchedulingConfig.class)
                .run(context -> {
                    org.springframework.scheduling.TaskScheduler scheduler =
                            context.getBean(name, org.springframework.scheduling.TaskScheduler.class);
                    var handled = new java.util.concurrent.CountDownLatch(1);
                    scheduler.schedule(() -> {
                        try {
                            throw new IllegalStateException("Refused: Marie, +15145550199");
                        } finally {
                            handled.countDown();
                        }
                    }, java.time.Instant.now());
                    assertThat(handled.await(3, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                    scheduler.scheduleWithFixedDelay(() -> {
                        throw error;
                    }, java.time.Instant.now(), java.time.Duration.ofMinutes(1));
                    org.mockito.Mockito.verify(fatalErrors, org.mockito.Mockito.timeout(5_000))
                            .shutDown(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.same(error));
                });
        assertThat(output).contains("scheduled task").doesNotContain("Marie", "+15145550199");
    }

}
