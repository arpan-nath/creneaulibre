package com.creneaulibre.backend.consent;

/** A message to the contact, or the work of somebody else on its entries, was too long: the opt-out is not recorded. */
public class OptOutTimeoutException extends RuntimeException {

    OptOutTimeoutException() {
        // Nothing about the contact.
        super("The opt-out could not be recorded in time");
    }
}
