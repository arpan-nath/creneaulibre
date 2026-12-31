package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.ChannelConsentStatus;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.domain.WaitlistStatus;
import java.time.Instant;

public record WaitlistEntryDto(
        Long id,
        Long clinicId,
        Long serviceId,
        String patientName,
        String patientEmail,
        String patientPhone,
        NotifyChannel notifyChannel,
        WaitlistStatus status,
        Instant consentGivenAt,
        ChannelConsentStatus smsStatus,
        ChannelConsentStatus emailStatus,
        Instant createdAt) {

    public static WaitlistEntryDto from(WaitlistEntry entry) {
        return from(entry, entry.consentStatus(ContactChannel.SMS));
    }

    /** @param smsStatus the status that the clinic may see, computed over all the entries of the phone number */
    public static WaitlistEntryDto from(WaitlistEntry entry, ChannelConsentStatus smsStatus) {
        return new WaitlistEntryDto(
                entry.getId(),
                entry.getClinic().getId(),
                entry.getService().getId(),
                entry.getPatientName(),
                entry.getPatientEmail(),
                entry.getPatientPhone(),
                entry.getNotifyChannel(),
                entry.getStatus(),
                entry.getConsentGivenAt(),
                smsStatus,
                entry.consentStatus(ContactChannel.EMAIL),
                entry.getCreatedAt());
    }
}
