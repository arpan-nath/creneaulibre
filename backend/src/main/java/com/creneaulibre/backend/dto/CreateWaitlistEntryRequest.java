package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.ContactNormalizer;
import com.creneaulibre.backend.domain.NotifyChannel;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * @param patientEmail when given, checked by the service, which answers INVALID_CONTACT; this also bounds its length
 * @param patientPhone same with INVALID_CONTACT
 * @param smsConsentAttested must be true with a phone number; checked by the service, which answers CONSENT_REQUIRED
 * @param emailConsentAttested same with an email
 */
public record CreateWaitlistEntryRequest(
        @NotNull(message = "le service est obligatoire")
        Long serviceId,

        @NotBlank(message = "le nom du patient est obligatoire")
        @Size(max = 150, message = "le nom du patient ne doit pas dépasser 150 caractères")
        String patientName,

        String patientEmail,

        String patientPhone,

        @NotNull(message = "le canal de notification est obligatoire")
        NotifyChannel notifyChannel,

        Boolean smsConsentAttested,

        Boolean emailConsentAttested) {

    public CreateWaitlistEntryRequest {
        patientName = InputText.strip(patientName);
        patientEmail = InputText.blankToNull(patientEmail);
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

    /** Whether the clinic attests the consent of the patient for each contact entered, even if it is not used. */
    public boolean attestsEveryContact() {
        return (patientPhone == null || Boolean.TRUE.equals(smsConsentAttested))
                && (patientEmail == null || Boolean.TRUE.equals(emailConsentAttested));
    }
}
