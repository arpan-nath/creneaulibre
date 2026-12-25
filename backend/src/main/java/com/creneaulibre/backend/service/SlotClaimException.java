package com.creneaulibre.backend.service;

/** Refus de réclamation ; {@link Reason} et le message reprennent ceux du contrat d'API. */
public class SlotClaimException extends RuntimeException {

    public enum Reason {
        OFFER_NOT_FOUND("Offre introuvable."),
        OFFER_EXPIRED("Cette offre a expiré."),
        SLOT_ALREADY_CLAIMED("Ce créneau vient tout juste d'être pris."),
        WAITLIST_ENTRY_INELIGIBLE("Votre inscription à la liste d'attente ne permet plus de réclamer ce créneau.");

        private final String message;

        Reason(String message) {
            this.message = message;
        }
    }

    private final Reason reason;

    public SlotClaimException(Reason reason) {
        super(reason.message);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
