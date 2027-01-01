package com.creneaulibre.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.task.SimpleAsyncTaskSchedulerCustomizer;
import org.springframework.boot.task.ThreadPoolTaskSchedulerCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Applies to every scheduled task, present and future: the default handler of Spring logs the exception with its
 * message, which can quote patient data. As with that handler, an exception does not prevent the next run.
 *
 * <p>An Error shuts the application down, since the JVM may be in an inconsistent state. It is also thrown again, so that
 * the task does not run again meanwhile. The executor keeps it in the Future of the task, where nobody reads it and which
 * UncaughtErrorConfig does not see: it has to be handled here. True for a fixed delay, which all the tasks use; with
 * virtual threads, a fixed rate or a cron expression would log it several times.
 */
@Configuration
class ScheduledTaskErrorConfig {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskErrorConfig.class);

    private final FatalErrorShutdown fatalErrors;

    ScheduledTaskErrorConfig(FatalErrorShutdown fatalErrors) {
        this.fatalErrors = fatalErrors;
    }

    @Bean
    ThreadPoolTaskSchedulerCustomizer logsTaskErrorsWithoutMessages() {
        return scheduler -> scheduler.setErrorHandler(this::handle);
    }

    /** The scheduler that Spring Boot uses instead with spring.threads.virtual.enabled=true. */
    @Bean
    SimpleAsyncTaskSchedulerCustomizer logsVirtualThreadTaskErrorsWithoutMessages() {
        return scheduler -> scheduler.setErrorHandler(this::handle);
    }

    private void handle(Throwable error) {
        if (error instanceof Error fatal) {
            fatalErrors.shutDown("Unexpected error in a scheduled task", fatal);
            throw fatal;
        }
        log.error("Unexpected error in a scheduled task{}", StackTraces.withoutMessages(error));
    }
}
