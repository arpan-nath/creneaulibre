package com.creneaulibre.backend.config;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

/**
 * After an Error, the JVM may be in an inconsistent state: the application closes its context, then ends the JVM with a
 * code that makes the platform restart it (restartPolicyType ON_FAILURE in railway.json).
 *
 * <p>Closing the context waits for the running requests, tasks and notifications, possibly for the very thread that
 * failed. That one therefore never waits: a dedicated thread does the work. It is not a daemon, so that the JVM does not
 * end before it. Another thread halts the JVM if the whole takes too long, since System.exit can hang as well, on a
 * shutdown hook.
 */
@Component
public class FatalErrorShutdown {

    private static final Logger log = LoggerFactory.getLogger(FatalErrorShutdown.class);

    static final String THREAD_NAME = "fatal-error-shutdown";

    private static final int EXIT_CODE = 1;

    /** Above the 20 seconds that the queued notifications have to leave (NotificationConfig). */
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final ApplicationContext context;
    private final ApplicationExit exit;
    private final Duration timeout;
    private final AtomicBoolean started = new AtomicBoolean();

    @Autowired
    public FatalErrorShutdown(ApplicationContext context, ApplicationExit exit) {
        this(context, exit, TIMEOUT);
    }

    FatalErrorShutdown(ApplicationContext context, ApplicationExit exit, Duration timeout) {
        this.context = context;
        this.exit = exit;
        this.timeout = timeout;
    }

    /**
     * Returns at once. Every error is logged, without its message, but only the first one starts the shutdown.
     *
     * @param where what failed, without any patient data
     */
    public void shutDown(String where, Error error) {
        try {
            log.error("{}: the application shuts down{}", where, StackTraces.withoutMessages(error));
        } finally {
            // Even if the log fails, for example when the memory is exhausted.
            if (started.compareAndSet(false, true)) {
                startShutdown();
            }
        }
    }

    private void startShutdown() {
        try {
            // First, so that the shutdown never runs without a limit. A daemon still runs during System.exit.
            start(Thread.ofPlatform().name("fatal-error-halt").daemon(true).unstarted(this::haltAfterTimeout));
            start(Thread.ofPlatform().name(THREAD_NAME).daemon(false).unstarted(this::closeThenExit));
        } catch (Error noThreadLeft) {
            // "Unable to create native thread" is itself an OutOfMemoryError. Closing from here could be a deadlock.
            exit.halt(EXIT_CODE);
        }
    }

    /** Overridden by a test. */
    void start(Thread thread) {
        thread.start();
    }

    private void closeThenExit() {
        try {
            exit.close(context, EXIT_CODE);
        } catch (Exception | Error e) {
            // Not swallowed: the JVM ends right after.
            log.error("The context could not be closed{}", StackTraces.withoutMessages(e));
        } finally {
            exit.exit(EXIT_CODE);
        }
    }

    /** Does not log: a log that blocks would prevent the halt. */
    private void haltAfterTimeout() {
        try {
            Thread.sleep(timeout);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            exit.halt(EXIT_CODE);
        }
    }
}
