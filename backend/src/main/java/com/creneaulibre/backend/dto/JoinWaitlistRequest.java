package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.ContactNormalizer;
import com.creneaulibre.backend.domain.NotifyChannel;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Inscription par le patient : mêmes règles que {@link CreateWaitlistEntryRequest}, plus le consentement. */
public record JoinWaitlistRequest(
        @NotNull(message = "le service est obligatoire")
        Long serviceId,

        @NotBlank(message = "le nom du patient est obligatoire")
        @Size(max = 150, message = "le nom du patient ne doit pas dépasser 150 caractères")
        String patientName,

        String patientEmail,

        String patientPhone,

        @NotNull(message = "le canal de notification est obligatoire")
        NotifyChannel notifyChannel,

        @NotNull(message = CONSENT_REQUIRED)
        @AssertTrue(message = CONSENT_REQUIRED)
        Boolean consent) {

    private static final String CONSENT_REQUIRED = "le consentement du patient est obligatoire";

    /** Invalid contacts are kept, so that the service refuses them with INVALID_CONTACT. */
    public JoinWaitlistRequest {
        patientName = InputText.strip(patientName);
        patientEmail = ContactNormalizer.lowerCaseEmail(patientEmail);
        patientPhone = InputText.blankToNull(patientPhone);
    }

    /** E.164 form of the phone number, or null without a valid one. */
    public String normalizedPhone() {
        return ContactNormalizer.phone(patientPhone);
    }

    @AssertTrue(message = "le courriel du patient est obligatoire pour ce canal de notification")
    public boolean isEmailPresentIfRequired() {
        return notifyChannel == null || notifyChannel == NotifyChannel.SMS || patientEmail != null;
    }

    @AssertTrue(message = "le téléphone du patient est obligatoire pour ce canal de notification")
    public boolean isPhonePresentIfRequired() {
        return notifyChannel == null || notifyChannel == NotifyChannel.EMAIL || patientPhone != null;
    }

    /** Ne pas journaliser les données personnelles. */
    @Override
    public String toString() {
        return "JoinWaitlistRequest[serviceId=" + serviceId + ", notifyChannel=" + notifyChannel + "]";
    }
}
