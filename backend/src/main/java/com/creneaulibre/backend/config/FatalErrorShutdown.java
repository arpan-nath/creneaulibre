package com.creneaulibre.backend.config;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.context.LifecycleProperties;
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

    private final ApplicationContext context;
    private final ApplicationExit exit;
    private final Duration haltTimeout;
    private final AtomicBoolean started = new AtomicBoolean();

    @Autowired
    FatalErrorShutdown(ApplicationContext context, ApplicationExit exit, ObjectProvider<LifecycleProperties> lifecycle) {
        // Computed now: as little as possible is done after an Error. Without the bean, the default of Spring Boot.
        this(context, exit, ShutdownTimeouts.halt(
                lifecycle.getIfAvailable(LifecycleProperties::new).getTimeoutPerShutdownPhase()));
    }

    /** For the tests. */
    public FatalErrorShutdown(ApplicationContext context, ApplicationExit exit, Duration haltTimeout) {
        this.context = context;
        this.exit = exit;
        this.haltTimeout = haltTimeout;
    }

    /**
     * Returns as soon as the error is logged. Every error is logged, without its message, but only the first one starts
     * the shutdown.
     *
     * <p>The log can block forever, for example if nothing reads the standard output any more. The halt is therefore
     * scheduled before it. The context is closed after it, so that the JVM does not end before the error is logged.
     *
     * @param where what failed, without any patient data
     */
    public void shutDown(String where, Error error) {
        boolean first = started.compareAndSet(false, true);
        // A daemon still runs during System.exit.
        if (first && !startOrHalt("fatal-error-halt", true, this::haltAfterTimeout)) {
            return;
        }
        try {
            log.error("{}: the application shuts down{}", where, StackTraces.withoutMessages(error));
        } finally {
            // Even if the log fails, for example when the memory is exhausted.
            if (first) {
                startOrHalt(THREAD_NAME, false, this::closeThenExit);
            }
        }
    }

    /** @return false if the JVM was halted instead, which only returns in a test */
    private boolean startOrHalt(String name, boolean daemon, Runnable task) {
        try {
            start(Thread.ofPlatform().name(name).daemon(daemon).unstarted(task));
            return true;
        } catch (Error noThreadLeft) {
            // "Unable to create native thread" is itself an OutOfMemoryError. Closing from here could be a deadlock, and
            // logging first could block without any limit.
            exit.halt(EXIT_CODE);
            return false;
        }
    }

    Duration haltTimeout() {
        return haltTimeout;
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
            Thread.sleep(haltTimeout);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            exit.halt(EXIT_CODE);
        }
    }
}
