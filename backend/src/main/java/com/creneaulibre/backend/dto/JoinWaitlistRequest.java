package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.ContactNormalizer;
import com.creneaulibre.backend.domain.NotifyChannel;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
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

        @Email(regexp = InputText.EMAIL_PATTERN, message = "le courriel du patient est invalide")
        @Size(max = 255, message = "le courriel du patient ne doit pas dépasser 255 caractères")
        String patientEmail,

        @Size(max = 32, message = "le téléphone du patient ne doit pas dépasser 32 caractères")
        String patientPhone,

        @NotNull(message = "le canal de notification est obligatoire")
        NotifyChannel notifyChannel,

        @NotNull(message = CONSENT_REQUIRED)
        @AssertTrue(message = CONSENT_REQUIRED)
        Boolean consent) {

    private static final String CONSENT_REQUIRED = "le consentement du patient est obligatoire";

    /** Le téléphone n'est mis sous forme canonique qu'après validation de sa longueur, voir normalizedPhone. */
    public JoinWaitlistRequest {
        patientName = InputText.strip(patientName);
        patientEmail = ContactNormalizer.email(patientEmail);
        patientPhone = InputText.blankToNull(patientPhone);
    }

    public String normalizedPhone() {
        return ContactNormalizer.phone(patientPhone);
    }

    @AssertTrue(message = "le courriel du patient est obligatoire pour ce canal de notification")
    public boolean isEmailPresentIfRequired() {
        return notifyChannel == null || notifyChannel == NotifyChannel.SMS || patientEmail != null;
    }

    @AssertTrue(message = "le téléphone du patient est obligatoire pour ce canal de notification")
    public boolean isPhonePresentIfRequired() {
        return notifyChannel == null || notifyChannel == NotifyChannel.EMAIL || normalizedPhone() != null;
    }

    /** Ne pas journaliser les données personnelles. */
    @Override
    public String toString() {
        return "JoinWaitlistRequest[serviceId=" + serviceId + ", notifyChannel=" + notifyChannel + "]";
    }
}
