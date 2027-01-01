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
     * The pool had no connection to give in time (spring.datasource.hikari.connection-timeout): the service is overloaded,
     * or its database is down. Never for an Error, which is not about the load.
     */
    public static boolean isPoolTimeout(Throwable error) {
        boolean timeout = false;
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof Error) {
                return false;
            }
            timeout |= cause instanceof SQLTransientConnectionException;
        }
        return timeout;
    }
}
