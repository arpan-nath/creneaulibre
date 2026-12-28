package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.service.SlotClaimResult;
import java.time.Instant;

public record ClaimOfferResponse(OfferStatus status, Long slotId, Instant startsAt, String clinicName,
        String clinicAddress, String clinicPhone) {

    public static ClaimOfferResponse from(SlotClaimResult result) {
        return new ClaimOfferResponse(OfferStatus.CLAIMED, result.slotId(), result.startsAt(), result.clinicName(),
                result.clinicAddress(), result.clinicPhone());
    }
}
