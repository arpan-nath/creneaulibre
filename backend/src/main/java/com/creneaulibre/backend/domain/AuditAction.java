package com.creneaulibre.backend.domain;

/** Operations recorded in the audit log. */
public enum AuditAction {
    SLOT_CREATED,
    SLOT_CANCELLED,
    STAFF_INVITED,
    STAFF_INVITATION_REVOKED,
    STAFF_INVITATION_ACCEPTED,
    STAFF_REMOVED,
    SERVICE_CREATED,
    SERVICE_UPDATED,
    SERVICE_PRICE_CHANGED,
    WAITLIST_ENTRY_DELETED,
    WAITLIST_CONSENT_RECORDED,
    WAITLIST_CONSENT_ATTESTED,
    /** The patient replied STOP or a similar keyword. */
    WAITLIST_SMS_OPTED_OUT,
    /** The patient replied START or a similar keyword. */
    WAITLIST_SMS_OPTED_IN,
    /** Twilio refused a message with the error 21610: the patient had opted out without the application knowing. */
    WAITLIST_SMS_CARRIER_OPT_OUT_21610,
    /** The patient used the link of an email. */
    WAITLIST_EMAIL_UNSUBSCRIBED,
    CLINIC_CONTACT_UPDATED
}
