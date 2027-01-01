package com.creneaulibre.backend.config;

import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;

/**
 * The only way for FatalErrorShutdown to end the application. An interface, so that no test ends its own JVM: the real
 * one, {@link SystemExit}, is registered by BackendApplication.main only, and a context without any does not start.
 */
public interface ApplicationExit {

    /** Closes the context: the running requests and the queued notifications have time to end. Does not end the JVM. */
    default void close(ApplicationContext context, int code) {
        SpringApplication.exit(context, () -> code);
    }

    /** Runs the shutdown hooks, and does not return. */
    void exit(int code);

    /** Ends the JVM at once, without the shutdown hooks. */
    void halt(int code);
}
