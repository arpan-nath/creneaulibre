package com.creneaulibre.backend.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Same password rules as {@link RegisterRequest}. */
public record AcceptInvitationRequest(
        @NotBlank(message = "le mot de passe est obligatoire")
        @Size(min = 8, message = "le mot de passe doit contenir au moins 8 caractères")
        String password) {

    @AssertTrue(message = "le mot de passe ne doit pas dépasser 72 octets")
    public boolean isPasswordWithinBcryptLimit() {
        return InputText.isWithinBcryptLimit(password);
    }

    /** Never log the password. */
    @Override
    public String toString() {
        return "AcceptInvitationRequest[]";
    }
}
