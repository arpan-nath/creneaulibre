package com.creneaulibre.backend.dto;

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
        Instant createdAt) {

    public static WaitlistEntryDto from(WaitlistEntry entry) {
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
                entry.getCreatedAt());
    }
}
