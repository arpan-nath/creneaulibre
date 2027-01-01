package com.creneaulibre.backend.config;

import java.time.Duration;

/**
 * How long closing the context can take. Spring stops its lifecycle phases one after the other, each with the timeout
 * spring.lifecycle.timeout-per-shutdown-phase, and only then destroys the executors, which wait for their tasks.
 */
public final class ShutdownTimeouts {

    /** For the queued notifications to leave, once the phases are stopped. */
    public static final Duration NOTIFICATIONS = Duration.ofSeconds(20);

    /**
     * The requests in progress, the web server, the executors with the scheduler, then the logging system of Spring Boot.
     * HaltTimeoutTest counts them in the real application, and fails if there are more.
     */
    private static final int PHASES = 4;

    /** For the rest: the other beans, the database connections, the shutdown hooks. */
    private static final Duration MARGIN = Duration.ofSeconds(10);

    private ShutdownTimeouts() {
    }

    /** Above the sum of the timeouts, so that the halt never interrupts a graceful shutdown. */
    static Duration halt(Duration perPhase) {
        return perPhase.multipliedBy(PHASES).plus(NOTIFICATIONS).plus(MARGIN);
    }
}
