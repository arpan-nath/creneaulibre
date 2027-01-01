package com.creneaulibre.backend.config;

/** For the code that catches the exceptions of an HTTP client, or of the transactions of Spring. */
public final class WrappedErrors {

    private WrappedErrors() {
    }

    /**
     * Throws the Error that caused the exception, if any. The HTTP client of Spring wraps an Error in an IOException,
     * then in an exception, and its transactions do so when they cannot begin: it must shut the application down, not
     * be handled as a failed call.
     */
    public static void throwIfError(RuntimeException e) {
        for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof Error error) {
                throw error;
            }
        }
    }
}
