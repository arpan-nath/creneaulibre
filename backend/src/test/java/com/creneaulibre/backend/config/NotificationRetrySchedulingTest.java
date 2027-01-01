package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.creneaulibre.backend.notification.NotificationRetryJob;
import com.creneaulibre.backend.notification.OpsAlertService;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

class NotificationRetrySchedulingTest {

    private final NotificationRetryJob retries = mock();
    private final OpsAlertService alerts = mock();

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(NotificationRetryJob.class, () -> retries)
            .withBean(OpsAlertService.class, () -> alerts)
            .withUserConfiguration(NotificationRetrySchedulingConfig.class);

    /** With the real application.yml. A fixed delay, as ScheduledTaskErrorConfig expects. */
    @Test
    void runsEvery15SecondsByDefault() {
        runner.withInitializer(new ConfigDataApplicationContextInitializer()).run(started ->
                assertThat(started.getBean(ScheduledTaskHolder.class).getScheduledTasks()).hasSize(2)
                        .allSatisfy(task -> assertThat(((FixedDelayTask) task.getTask()).getIntervalDuration())
                                .isEqualTo(Duration.ofSeconds(15))));
    }

    @Test
    void canBeDisabled() {
        runner.withPropertyValues("app.notification.retry.poll-interval=45s", "app.notification.retry.enabled=false")
                .run(started -> assertThat(started).doesNotHaveBean(ScheduledTaskHolder.class));
    }

    /** With the scheduler of the application: the Error is not left in the Future of the task. */
    @Test
    void anErrorShutsTheApplicationDown() {
        FatalErrorShutdown fatalErrors = mock();
        Error error = new NoClassDefFoundError("x");
        doThrow(error).when(retries).dispatchDue();

        runner.withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
                .withBean(FatalErrorShutdown.class, () -> fatalErrors)
                .withUserConfiguration(ScheduledTaskErrorConfig.class)
                .withPropertyValues("app.notification.retry.poll-interval=20ms")
                .run(started -> verify(fatalErrors, timeout(10_000)).shutDown(any(), same(error)));
    }
}
