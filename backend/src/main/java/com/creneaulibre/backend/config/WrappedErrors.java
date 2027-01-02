package com.creneaulibre.backend.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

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
        for (Throwable cause : causes(e.getCause())) {
            if (cause instanceof Error error) {
                throw error;
            }
        }
    }

    /** The throwable and its causes, in order, stopping before a cycle. */
    public static List<Throwable> causes(Throwable first) {
        List<Throwable> chain = new ArrayList<>();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = first; cause != null && seen.add(cause); cause = cause.getCause()) {
            chain.add(cause);
        }
        return chain;
    }
}
