package com.creneaulibre.backend.domain;

/**
 * Wording about consent and opt-out, in French and in English, and of all the messages sent to the patients. The
 * version is stored with each consent: change {@link #CURRENT_VERSION} whenever a text changes, here or in the forms of
 * the frontend. ConsentTextsSyncTest compares these texts with those of the frontend.
 *
 * <p>{@code {clinic}} stands for the name of the clinic.
 */
public final class ConsentTexts {

    public static final String CURRENT_VERSION = "2026-12-31.v1";

    /** Checkbox of the public form, for both channels at once. */
    public static final String PUBLIC_WAITLIST_CONSENT_FR = "J'autorise {clinic} à m'envoyer des alertes par SMS ou "
            + "courriel quand un créneau se libère. Répondez STOP pour vous désinscrire.";
    public static final String PUBLIC_WAITLIST_CONSENT_EN = "I authorize {clinic} to send me alerts by text message "
            + "or email when a slot opens up. Reply STOP to unsubscribe.";

    /** Checkboxes of the public form, once it has one per channel. */
    public static final String PUBLIC_WAITLIST_CONSENT_SMS_FR = "J'accepte de recevoir des alertes de {clinic} par SMS "
            + "quand un créneau se libère. Je peux me désinscrire à tout moment en répondant STOP.";
    public static final String PUBLIC_WAITLIST_CONSENT_SMS_EN = "I agree to receive alerts from {clinic} by text "
            + "message (SMS) when a slot opens up. I can unsubscribe at any time by replying STOP.";
    public static final String PUBLIC_WAITLIST_CONSENT_EMAIL_FR = "J'accepte de recevoir des alertes de {clinic} par "
            + "courriel quand un créneau se libère. Chaque courriel contient un lien de désinscription.";
    public static final String PUBLIC_WAITLIST_CONSENT_EMAIL_EN = "I agree to receive alerts from {clinic} by email "
            + "when a slot opens up. Each email contains an unsubscribe link.";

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

    /** Only characters of GSM-7: a single other one, such as a guillemet, makes the SMS cost more than twice. */
    private static final String OFFER_SMS = """
            %s : un créneau s'est libéré pour %s. Premier arrivé, premier servi : %s
            %s / %s""";

    private static final String OFFER_EMAIL_SUBJECT = "Un créneau s'est libéré – %s";
    private static final String OFFER_EMAIL = """
            Bonjour %s,

            Un créneau s'est libéré à %s pour « %s ».
            Premier arrivé, premier servi. Pour le réserver :

            %s

            --
            %s
            %s
            %s
            """;

    private ConsentTexts() {
    }

    public static String offerSms(String clinicName, String serviceName, String claimUrl) {
        return OFFER_SMS.formatted(clinicName, serviceName, claimUrl, SMS_STOP_NOTICE_FR, SMS_STOP_NOTICE_EN);
    }

    /** On a single line, unlike the name of a clinic, which is free. */
    public static String offerEmailSubject(String clinicName) {
        return OFFER_EMAIL_SUBJECT.formatted(clinicName).replaceAll("\\s+", " ");
    }

    public static String offerEmail(String patientName, String clinicName, String serviceName, String claimUrl,
            String unsubscribeUrl) {
        return OFFER_EMAIL.formatted(patientName, clinicName, serviceName, claimUrl,
                EMAIL_UNSUBSCRIBE_NOTICE_FR, EMAIL_UNSUBSCRIBE_NOTICE_EN, unsubscribeUrl);
    }
}
