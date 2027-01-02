package com.creneaulibre.backend.consent;

import java.time.Duration;

/**
 * When the recording of an opt-out must be over, whatever it waited for: connections, and all its attempts. A single one is
 * passed to all its steps. Twilio, for a STOP, and the frontend, for the unsubscribe link, give up after 15 seconds, and
 * only the caller can then tell that something went wrong.
 *
 * <p>The worst case is 13 seconds: {@link #TOTAL}; 1 second more if the pool gives a connection at the last moment, and
 * finds out that it is dead (spring.datasource.hikari.validation-timeout); and 1 second for the statement.
 */
public final class OptOutDeadline {

    public static final Duration TOTAL = Duration.ofSeconds(11);

    /**
     * The longest wait for a connection (spring.datasource.hikari.connection-timeout, checked by ApplicationSettingsTest).
     * It cannot be shortened for a single request, so the last attempt starts that long before the end.
     */
    public static final Duration CONNECTION_WAIT = Duration.ofSeconds(3);

    private final long start = System.nanoTime();
    private final Duration total;
    private final Duration connectionWait;

    /** For the tests. */
    OptOutDeadline(Duration total, Duration connectionWait) {
        this.total = total;
        this.connectionWait = connectionWait;
    }

    /** To be called at the beginning of the request. */
    public static OptOutDeadline start() {
        return new OptOutDeadline(TOTAL, CONNECTION_WAIT);
    }

    /** A shorter budget, for a caller that must answer sooner than the usual 15 seconds. */
    public static OptOutDeadline start(Duration total) {
        return new OptOutDeadline(total, CONNECTION_WAIT);
    }

    /** Whether another attempt would still have the time to wait for a connection, after this pause. */
    boolean allowsAnAttemptAfter(Duration pause) {
        return remaining().minus(pause).compareTo(connectionWait) >= 0;
    }

    /**
     * Timeout of the transaction of an attempt that starts now. Spring counts it from the moment when the connection is
     * there, hence without the wait for it. In whole seconds, and at least 1, since 0 would expire at once.
     */
    int statementSeconds() {
        return (int) Math.max(1, remaining().minus(connectionWait).toSeconds());
    }

    private Duration remaining() {
        return total.minusNanos(System.nanoTime() - start);
    }
}
