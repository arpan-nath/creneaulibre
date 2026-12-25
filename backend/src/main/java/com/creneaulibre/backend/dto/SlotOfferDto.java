package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.SlotOffer;
import java.time.Instant;

public record SlotOfferDto(
        Long id,
        Long slotId,
        Long waitlistEntryId,
        String patientName,
        NotifyChannel notifyChannel,
        String token,
        String claimUrl,
        OfferStatus status,
        Instant sentAt,
        Instant expiresAt,
        Instant claimedAt) {

    public static SlotOfferDto from(SlotOffer offer, String claimUrl, Instant now) {
        return new SlotOfferDto(
                offer.getId(),
                offer.getSlot().getId(),
                offer.getWaitlistEntry().getId(),
                offer.getWaitlistEntry().getPatientName(),
                offer.getWaitlistEntry().getNotifyChannel(),
                offer.getToken(),
                claimUrl,
                offer.displayedStatusAt(now),
                offer.getSentAt(),
                offer.getExpiresAt(),
                offer.getClaimedAt());
    }
}
