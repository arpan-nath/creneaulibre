package com.creneaulibre.backend.consent;

import java.sql.SQLException;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;

/**
 * The database refused to record an opt-out, for a reason that another attempt would not change: missing table, full disk,
 * refused value... Answered as 503 SERVICE_BUSY, like {@link OptOutTimeoutException}: nothing is wrong with the request,
 * and its author must see that it is not recorded.
 */
public class OptOutNotRecordedException extends RuntimeException {

    OptOutNotRecordedException(RuntimeException cause) {
        // Nothing about the contact, unlike the message of the cause, which must not be logged.
        super("The database refused to record the opt-out", cause);
    }

    /** Not a bug of the application, which stays a 500. */
    static boolean isFromTheDatabase(RuntimeException error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof DataAccessException || cause instanceof TransactionException
                    || cause instanceof SQLException) {
                return true;
            }
        }
        return false;
    }

    /** For the logs: the type of the failure, rather than this one. */
    public static String typeOf(RuntimeException error) {
        return (error instanceof OptOutNotRecordedException ? error.getCause() : error).getClass().getSimpleName();
    }
}
