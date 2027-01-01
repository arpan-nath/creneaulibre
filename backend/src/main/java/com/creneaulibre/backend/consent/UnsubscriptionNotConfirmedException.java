package com.creneaulibre.backend.consent;

/**
 * An unsubscription is recorded, but waits ({@link InboundOptOuts.PendingUnsubscription#BLOCKED}), and nothing proves that
 * the emails are refused meanwhile ({@link ContactOptOuts#pendingStatus}). Never expected, unless the row was handled in
 * between. Answered as 503 SERVICE_BUSY: the patient must not be promised that no email will come.
 */
public class UnsubscriptionNotConfirmedException extends RuntimeException {

    public UnsubscriptionNotConfirmedException() {
        // Nothing about the contact.
        super("The unsubscription waits, but the emails are not refused");
    }
}
