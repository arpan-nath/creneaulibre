package com.creneaulibre.backend.domain;

/** Whether a patient can be notified on a channel: only {@link #OK} allows it. */
public enum ChannelConsentStatus {
    OK, NO_CONSENT, OPTED_OUT, NOT_PROVIDED
}
