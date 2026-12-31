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
 * <p>An Error is thrown again, never swallowed: the JVM may be in an inconsistent state. The task then <b>does not run
 * again until the application restarts</b>. The executor keeps the Error in the Future of the task, where nobody reads
 * it and which UncaughtErrorConfig does not see: it has to be logged here. True for a fixed delay, which all the tasks
 * use; with virtual threads, a fixed rate or a cron expression would log it several times.
 */
@Configuration
class ScheduledTaskErrorConfig {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskErrorConfig.class);

    @Bean
    ThreadPoolTaskSchedulerCustomizer logsTaskErrorsWithoutMessages() {
        return scheduler -> scheduler.setErrorHandler(ScheduledTaskErrorConfig::handle);
    }

    /** The scheduler that Spring Boot uses instead with spring.threads.virtual.enabled=true. */
    @Bean
    SimpleAsyncTaskSchedulerCustomizer logsVirtualThreadTaskErrorsWithoutMessages() {
        return scheduler -> scheduler.setErrorHandler(ScheduledTaskErrorConfig::handle);
    }

    private static void handle(Throwable error) {
        log.error("Unexpected error in a scheduled task{}", StackTraces.withoutMessages(error));
        if (error instanceof Error fatal) {
            throw fatal;
        }
    }
}
