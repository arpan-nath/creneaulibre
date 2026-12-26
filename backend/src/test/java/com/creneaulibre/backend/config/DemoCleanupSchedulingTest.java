package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.creneaulibre.backend.service.DemoClinicCleanupService;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

/** ExpirationSchedulingTest checks that nothing is scheduled in the test profile. */
class DemoCleanupSchedulingTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(DemoClinicCleanupService.class, () -> mock(DemoClinicCleanupService.class))
            .withUserConfiguration(DemoCleanupSchedulingConfig.class, ExpirationSchedulingConfig.class)
            .withPropertyValues("app.expiration.enabled=false", "app.demo-cleanup.interval=2h");

    @Test
    void runsAtTheConfiguredIntervalEvenWithoutTheExpirationJob() {
        runner.run(started ->
                assertThat(started.getBean(ScheduledTaskHolder.class).getScheduledTasks()).singleElement()
                        .satisfies(task -> assertThat(((FixedDelayTask) task.getTask()).getIntervalDuration())
                                .isEqualTo(Duration.ofHours(2))));
    }

    @Test
    void canBeDisabled() {
        runner.withPropertyValues("app.demo-cleanup.enabled=false").run(started ->
                assertThat(started).doesNotHaveBean(ScheduledTaskHolder.class));
    }
}
