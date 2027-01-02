package com.creneaulibre.backend.dto;

/**
 * The unsubscription is recorded and already blocks the emails of the clinic, but is not applied yet. Same format as an
 * error, hence in French: the frontend has its own texts, by code.
 */
public record UnsubscribeRecordedResponse(String code, String message) implements UnsubscribeAnswer {

    /** Text approved by Arpan, like its English version in docs/API_CONTRACT.md: not to be changed without a green light. */
    public static final UnsubscribeRecordedResponse PENDING = new UnsubscribeRecordedResponse("UNSUBSCRIBE_RECORDED_PENDING",
            "Votre demande est enregistrée. Vous ne recevrez plus de courriels de cette clinique.");
}
