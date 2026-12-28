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
    CLINIC_CONTACT_UPDATED
}
