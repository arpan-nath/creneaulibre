package com.creneaulibre.backend.consent;

/** The database was too busy for an opt-out: it is not recorded, or not applied yet. Answered as 503 SERVICE_BUSY. */
public class OptOutTimeoutException extends RuntimeException {

    OptOutTimeoutException() {
        this(null);
    }

    OptOutTimeoutException(RuntimeException cause) {
        // Nothing about the contact.
        super("The opt-out could not be recorded or applied in time", cause);
    }
}
