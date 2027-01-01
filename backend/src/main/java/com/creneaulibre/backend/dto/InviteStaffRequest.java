package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.ContactNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record InviteStaffRequest(
        @NotBlank(message = "le courriel est obligatoire")
        @Email(regexp = InputText.EMAIL_PATTERN, message = "le courriel est invalide")
        @Size(max = 255, message = "le courriel ne doit pas dépasser 255 caractères")
        String email) {

    public InviteStaffRequest {
        email = ContactNormalizer.lowerCaseEmail(email);
    }
}
