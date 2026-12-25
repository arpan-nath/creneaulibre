package com.creneaulibre.backend.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;

/** @param practitionerName applied to all the events; null to use the SUMMARY of each one instead */
public record ImportIcsRequest(
        @NotNull(message = "le service est obligatoire")
        Long serviceId,

        @Size(max = 150, message = "le nom du praticien ne doit pas dépasser 150 caractères")
        String practitionerName,

        @NotBlank(message = "le contenu du calendrier est obligatoire")
        String icsContent) {

    private static final int MAX_BYTES = 256 * 1024;

    public ImportIcsRequest {
        practitionerName = InputText.blankToNull(practitionerName);
    }

    @AssertTrue(message = "le calendrier ne doit pas dépasser 256 Ko")
    public boolean isContentWithinLimit() {
        return icsContent == null || icsContent.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
    }

    /** Never log the calendar, which may contain personal information. */
    @Override
    public String toString() {
        return "ImportIcsRequest[serviceId=" + serviceId + "]";
    }
}
