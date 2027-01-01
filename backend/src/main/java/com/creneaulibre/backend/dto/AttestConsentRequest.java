package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.ContactChannel;
import jakarta.validation.constraints.NotNull;

/** @param consentAttested checked by the service, which answers CONSENT_REQUIRED unless it is true */
public record AttestConsentRequest(
        @NotNull(message = "le canal est obligatoire")
        ContactChannel channel,

        Boolean consentAttested) {
}
