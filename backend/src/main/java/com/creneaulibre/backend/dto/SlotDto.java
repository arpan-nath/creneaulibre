package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotStatus;
import java.time.Instant;

public record SlotDto(
        Long id,
        Long clinicId,
        Long serviceId,
        String practitionerName,
        Instant startsAt,
        Instant endsAt,
        SlotStatus status) {

    public static SlotDto from(Slot slot) {
        return new SlotDto(
                slot.getId(),
                slot.getClinic().getId(),
                slot.getService().getId(),
                slot.getPractitionerName(),
                slot.getStartsAt(),
                slot.getEndsAt(),
                slot.getStatus());
    }
}
