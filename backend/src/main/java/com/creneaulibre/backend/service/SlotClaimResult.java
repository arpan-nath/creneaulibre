package com.creneaulibre.backend.service;

import java.time.Instant;

public record SlotClaimResult(Long slotId, Instant startsAt, String clinicName, String clinicAddress,
        String clinicPhone) {
}
