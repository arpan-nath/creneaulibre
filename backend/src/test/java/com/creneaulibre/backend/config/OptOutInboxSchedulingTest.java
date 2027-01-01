package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.creneaulibre.backend.notification.OptOutInboxJob;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

class OptOutInboxSchedulingTest {

    private final OptOutInboxJob job = mock();

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(OptOutInboxJob.class, () -> job)
            .withUserConfiguration(OptOutInboxSchedulingConfig.class);

    /** With the real application.yml, and even if the retries of the messages are stopped. Fixed delays, as ScheduledTaskErrorConfig expects. */
    @Test
    void appliesEverySecondAndPurgesEveryHourByDefault() {
        runner.withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("app.notification.retry.enabled=false")
                .run(started -> assertThat(started.getBean(ScheduledTaskHolder.class).getScheduledTasks())
                        .extracting(task -> ((FixedDelayTask) task.getTask()).getIntervalDuration())
                        .containsExactlyInAnyOrder(Duration.ofSeconds(1), Duration.ofHours(1)));
    }

    /** With the scheduler of the application: the Error is not left in the Future of the task. */
    @Test
    void anErrorShutsTheApplicationDown() {
        FatalErrorShutdown fatalErrors = mock();
        Error error = new NoClassDefFoundError("x");
        doThrow(error).when(job).applyDue();

        runner.withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
                .withBean(FatalErrorShutdown.class, () -> fatalErrors)
                .withUserConfiguration(ScheduledTaskErrorConfig.class)
                .withPropertyValues("app.opt-out-inbox.poll-interval=20ms", "app.opt-out-inbox.purge-interval=1h")
                .run(started -> verify(fatalErrors, timeout(10_000)).shutDown(any(), same(error)));
    }
}
