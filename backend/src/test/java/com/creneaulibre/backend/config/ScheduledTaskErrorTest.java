package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.StringUtils;

/** An Error in a scheduled task; it also shuts the application down (FatalErrorShutdownTest). For the exceptions, which do not stop the task, see NoPatientPiiInLogsGuardTest. */
@ExtendWith(OutputCaptureExtension.class)
class ScheduledTaskErrorTest {

    @Configuration
    @EnableScheduling
    static class Scheduling {
    }

    /** With both schedulers of Spring Boot, and a fixed delay, as all the tasks of the application. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void anErrorIsLoggedOnceWithoutItsMessagesAndPropagated(boolean virtualThreads, CapturedOutput output) {
        Error error = new OutOfMemoryError("Refused: Marie, +15145550199");
        AtomicInteger runs = new AtomicInteger();
        String errorStream = output.getErr();

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
                .withBean(ApplicationExit.class, () -> new RecordingExit(false))
                .withUserConfiguration(Scheduling.class, FatalErrorShutdown.class, ScheduledTaskErrorConfig.class)
                .withPropertyValues("spring.threads.virtual.enabled=" + virtualThreads)
                .run(context -> {
                    ScheduledFuture<?> task = context.getBean(TaskScheduler.class).scheduleWithFixedDelay(() -> {
                        runs.incrementAndGet();
                        throw error;
                    }, Duration.ofMillis(200));

                    // If the handler swallowed it, the task would run again and this would time out.
                    assertThat(catchThrowableOfType(ExecutionException.class, () -> task.get(3, TimeUnit.SECONDS)))
                            .hasCause(error);
                });

        assertThat(runs).hasValue(1);
        assertThat(output).contains("scheduled task", "\tat ").doesNotContain("Marie", "+15145550199");
        assertThat(StringUtils.countOccurrencesOf(output.getAll(), "java.lang.OutOfMemoryError")).isEqualTo(1);
        assertThat(output.getErr()).isEqualTo(errorStream);
    }
}
