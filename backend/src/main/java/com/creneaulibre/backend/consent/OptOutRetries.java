package com.creneaulibre.backend.consent;

import com.creneaulibre.backend.config.ConnectionFailures;
import com.creneaulibre.backend.config.WrappedErrors;
import java.sql.SQLTimeoutException;
import java.time.Duration;
import java.util.function.Supplier;
import org.hibernate.TransactionException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.TransactionTimedOutException;

/** Which failures of the database an opt-out survives, and until when. */
final class OptOutRetries {

    private static final int MAX_CONFLICTS = 5;

    private static final Duration PAUSE = Duration.ofMillis(250);

    private OptOutRetries() {
    }

    /**
     * Tries again until the deadline if the database gives up, or has no connection to give: Twilio does not repeat its
     * requests, and the opt-out would be lost. The work can be repeated: the connection may have been lost at the commit.
     *
     * @throws OptOutTimeoutException if the database was still too busy at the last attempt, or if it is too late for one
     */
    static <T> T retried(OptOutDeadline deadline, Supplier<T> work) {
        if (!deadline.allowsAnAttemptAfter(Duration.ZERO)) {
            // An earlier step of the same request took the time: even a first attempt could end after the caller gave up.
            throw new OptOutTimeoutException();
        }
        int conflicts = 0;
        while (true) {
            Duration pause = PAUSE;
            try {
                return work.get();
            } catch (RuntimeException e) {
                WrappedErrors.throwIfError(e);
                if (e instanceof ConcurrencyFailureException) {
                    if (++conflicts == MAX_CONFLICTS) {
                        // Not 409: nothing is wrong with the request.
                        throw new OptOutTimeoutException(e);
                    }
                    pause = Duration.ZERO;
                } else if (!isTimeout(e) && !ConnectionFailures.isConnectionFailure(e)) {
                    throw e;
                }
                if (!deadline.allowsAnAttemptAfter(pause) || !paused(pause)) {
                    throw new OptOutTimeoutException(e);
                }
            }
        }
    }

    /**
     * The transaction or its statement reached its timeout, so it was rolled back. Spring has exceptions for it, but
     * Hibernate, which refuses a statement once the time is over, only gives a JpaSystemException around its own.
     */
    static boolean isTimeout(RuntimeException error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof TransactionTimedOutException || cause instanceof QueryTimeoutException
                    || cause instanceof SQLTimeoutException
                    // Of JdbcCoordinatorImpl. This type has other uses, and no subclass for this one.
                    || cause instanceof TransactionException && "transaction timeout expired".equals(cause.getMessage())) {
                return true;
            }
        }
        return false;
    }

    /** @return false if the thread was interrupted: the application is stopping */
    static boolean paused(Duration pause) {
        try {
            Thread.sleep(pause);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
