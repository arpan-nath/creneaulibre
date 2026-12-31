package com.creneaulibre.backend.domain;

/**
 * Wording about consent and opt-out, in French and in English. The version is stored with each consent: change
 * {@link #CURRENT_VERSION} whenever a text changes, here or in the forms of the frontend.
 *
 * <p>{@code {clinic}} stands for the name of the clinic.
 */
public final class ConsentTexts {

    public static final String CURRENT_VERSION = "2026-12-31.v1";

    /** What a clinic attests for each contact that it enters; displayed by the frontend. */
    public static final String CLINIC_ATTESTATION_SMS_FR = "Je confirme que ce patient a accepté de recevoir des "
            + "messages de {clinic} par SMS au sujet des places libérées.";
    public static final String CLINIC_ATTESTATION_SMS_EN = "I confirm that this patient agreed to receive messages "
            + "from {clinic} by text message (SMS) about freed-up slots.";
    public static final String CLINIC_ATTESTATION_EMAIL_FR = "Je confirme que ce patient a accepté de recevoir des "
            + "messages de {clinic} par courriel au sujet des places libérées.";
    public static final String CLINIC_ATTESTATION_EMAIL_EN = "I confirm that this patient agreed to receive messages "
            + "from {clinic} by email about freed-up slots.";

    /** At the end of each SMS. */
    public static final String SMS_STOP_NOTICE_FR = "Répondez STOP pour vous désinscrire";
    public static final String SMS_STOP_NOTICE_EN = "Reply STOP to unsubscribe";

    /** At the end of each email, before the link. */
    public static final String EMAIL_UNSUBSCRIBE_NOTICE_FR =
            "Pour ne plus recevoir ces courriels, désinscrivez-vous ici :";
    public static final String EMAIL_UNSUBSCRIBE_NOTICE_EN = "To stop receiving these emails, unsubscribe here:";

    /** Once unsubscribed; displayed by the frontend. */
    public static final String EMAIL_UNSUBSCRIBED_FR = "Vous êtes désinscrit des courriels de {clinic}.";
    public static final String EMAIL_UNSUBSCRIBED_EN = "You are unsubscribed from emails from {clinic}.";

    private ConsentTexts() {
    }
}
