package com.creneaulibre.backend.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

public record CreateSlotRequest(
        @NotNull(message = "le service est obligatoire")
        Long serviceId,

        @NotBlank(message = "le nom du praticien est obligatoire")
        @Size(max = 150, message = "le nom du praticien ne doit pas dépasser 150 caractères")
        String practitionerName,

        @NotNull(message = "le début est obligatoire")
        Instant startsAt,

        @NotNull(message = "la fin est obligatoire")
        Instant endsAt) {

    private static final Instant MIN = Instant.parse("2000-01-01T00:00:00Z");
    private static final Instant MAX = Instant.parse("9999-01-01T00:00:00Z");

    /** Dates tronquées à la seconde, précision des colonnes DATETIME (MySQL arrondirait). */
    public CreateSlotRequest {
        practitionerName = InputText.strip(practitionerName);
        startsAt = startsAt == null ? null : startsAt.truncatedTo(ChronoUnit.SECONDS);
        endsAt = endsAt == null ? null : endsAt.truncatedTo(ChronoUnit.SECONDS);
    }

    @AssertTrue(message = "la fin doit être postérieure au début")
    public boolean isEndAfterStart() {
        return startsAt == null || endsAt == null || endsAt.isAfter(startsAt);
    }

    @AssertTrue(message = "les dates sont hors limites")
    public boolean isWithinSupportedRange() {
        return (startsAt == null || !startsAt.isBefore(MIN)) && (endsAt == null || endsAt.isBefore(MAX));
    }
}
