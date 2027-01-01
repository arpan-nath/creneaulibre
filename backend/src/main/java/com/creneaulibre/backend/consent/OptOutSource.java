package com.creneaulibre.backend.consent;

/** Where an opt-out or an opt-in comes from, as shown in the audit log. */
public enum OptOutSource {
    /** Reply of the patient, forwarded by Twilio. */
    TWILIO_WEBHOOK,
    /** Refusal of a message by Twilio, which already knew the opt-out. */
    TWILIO_21610,
    /** Link of an email. */
    PUBLIC_UNSUBSCRIBE
}
