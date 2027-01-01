package com.creneaulibre.backend.config;

import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientConnectionException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.CannotCreateTransactionException;

/**
 * Recognizes the failures of the database connections. Spring has several exceptions for them, depending on who asked for
 * the connection; the one of the driver or of the pool is among their causes.
 */
public final class ConnectionFailures {

    private ConnectionFailures() {
    }

    /** No connection was free in time, or it was lost: what it was doing may have been committed. */
    public static boolean isConnectionFailure(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof CannotCreateTransactionException || cause instanceof DataAccessResourceFailureException
                    || cause instanceof SQLTransientConnectionException
                    || cause instanceof SQLNonTransientConnectionException
                    || cause instanceof SQLRecoverableException) {
                return true;
            }
        }
        return false;
    }

    /**
     * All the connections of the pool were in use for too long (spring.datasource.hikari.connection-timeout): the service
     * is overloaded, and the same request can work in a moment. Not when the database refuses or loses the connections.
     *
     * <p>HikariCP has no exception of its own: only its message tells it from an error of the driver of the same type
     * (HikariPoolTimeoutTest). If it timed out because it could not connect, it gives the last failure as the cause.
     *
     * <p>Never for an Error, which is not about the load.
     */
    public static boolean isPoolTimeout(Throwable error) {
        boolean timeout = false;
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof Error || timeout) {
                return false;
            }
            timeout = cause instanceof SQLTransientConnectionException && cause.getMessage() != null
                    && cause.getMessage().contains("request timed out after");
        }
        return timeout;
    }
}
