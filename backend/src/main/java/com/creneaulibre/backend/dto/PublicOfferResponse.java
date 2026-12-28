package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.OfferStatus;
import java.time.Instant;

public record PublicOfferResponse(
        String token,
        OfferStatus status,
        Instant expiresAt,
        String clinicName,
        String serviceName,
        String practitionerName,
        Instant startsAt,
        Instant endsAt,
        String clinicAddress,
        String clinicPhone) {
}
