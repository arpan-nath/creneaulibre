package com.creneaulibre.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.task.SimpleAsyncTaskSchedulerCustomizer;
import org.springframework.boot.task.ThreadPoolTaskSchedulerCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Applies to every scheduled task, present and future: the default handler of Spring logs the exception with its
 * message, which can quote patient data. As with that handler, a failure does not prevent the next run.
 */
@Configuration
class ScheduledTaskErrorConfig {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTaskErrorConfig.class);

    @Bean
    ThreadPoolTaskSchedulerCustomizer logsTaskErrorsWithoutMessages() {
        return scheduler -> scheduler.setErrorHandler(ScheduledTaskErrorConfig::logWithoutMessages);
    }

    /** The scheduler that Spring Boot uses instead with spring.threads.virtual.enabled=true. */
    @Bean
    SimpleAsyncTaskSchedulerCustomizer logsVirtualThreadTaskErrorsWithoutMessages() {
        return scheduler -> scheduler.setErrorHandler(ScheduledTaskErrorConfig::logWithoutMessages);
    }

    private static void logWithoutMessages(Throwable error) {
        log.error("Unexpected error in a scheduled task{}", StackTraces.withoutMessages(error));
    }
}
