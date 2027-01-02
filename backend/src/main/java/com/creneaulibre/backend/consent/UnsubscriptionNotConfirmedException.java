package com.creneaulibre.backend.consent;

/**
 * An unsubscription is recorded, and blocks the emails, but waits behind a request that this version does not understand
 * ({@link InboundOptOuts.PendingUnsubscription#BLOCKED}). Answered as 503 SERVICE_BUSY: the page of the link shows an error
 * for it, whereas it shows any success as done.
 */
public class UnsubscriptionNotConfirmedException extends RuntimeException {

    public UnsubscriptionNotConfirmedException() {
        // Nothing about the contact.
        super("The unsubscription is recorded, but cannot be applied yet");
    }
}
