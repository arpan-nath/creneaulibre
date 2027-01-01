package com.creneaulibre.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;

/**
 * What no code catches, in any thread that has no handler of its own: without this one, the JVM prints it with its
 * message, which can quote patient data, on the standard error stream, outside the logs. The thread still ends.
 *
 * <p>An Error is never swallowed: the code lets it through without logging it, so that it is logged once, here, and
 * shuts the application down. An exception only ends its thread.
 */
@Configuration(proxyBeanMethods = false)
class UncaughtErrorConfig {

    private static final Logger log = LoggerFactory.getLogger(UncaughtErrorConfig.class);

    /** For the whole JVM: never removed, not even when the context is closed. */
    UncaughtErrorConfig(FatalErrorShutdown fatalErrors) {
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            if (error instanceof Error fatal) {
                fatalErrors.shutDown("Uncaught error, its thread ends", fatal);
            } else {
                log.error("Uncaught error, its thread ends{}", StackTraces.withoutMessages(error));
            }
        });
    }
}
