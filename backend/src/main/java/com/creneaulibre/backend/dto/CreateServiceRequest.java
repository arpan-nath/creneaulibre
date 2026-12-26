package com.creneaulibre.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateServiceRequest(
        @NotBlank(message = "le nom du service est obligatoire")
        @Size(max = 120, message = "le nom du service ne doit pas dépasser 120 caractères")
        String name,

        @NotNull(message = "la durée est obligatoire")
        @Min(value = 1, message = "la durée doit être d'au moins 1 minute")
        @Max(value = 1440, message = "la durée ne doit pas dépasser 1440 minutes")
        Integer durationMinutes,

        @Min(value = 0, message = "le prix ne doit pas être négatif")
        @Max(value = 10_000_000, message = "le prix ne doit pas dépasser 10 000 000 cents")
        Integer priceCents) {

    public CreateServiceRequest {
        name = InputText.strip(name);
    }
}
