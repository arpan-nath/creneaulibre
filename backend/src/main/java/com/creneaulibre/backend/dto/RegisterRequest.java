package com.creneaulibre.backend.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Locale;

public record RegisterRequest(
        @NotBlank(message = "le nom de la clinique est obligatoire")
        @Size(max = 150, message = "le nom de la clinique ne doit pas dépasser 150 caractères")
        String clinicName,

        @NotBlank(message = "le courriel est obligatoire")
        @Email(regexp = InputText.EMAIL_PATTERN, message = "le courriel est invalide")
        @Size(max = 255, message = "le courriel ne doit pas dépasser 255 caractères")
        String email,

        @NotBlank(message = "le mot de passe est obligatoire")
        @Size(min = 8, message = "le mot de passe doit contenir au moins 8 caractères")
        String password) {

    public RegisterRequest {
        clinicName = InputText.strip(clinicName);
        email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    @AssertTrue(message = "le mot de passe ne doit pas dépasser 72 octets")
    public boolean isPasswordWithinBcryptLimit() {
        return InputText.isWithinBcryptLimit(password);
    }

    /** Ne pas journaliser le mot de passe. */
    @Override
    public String toString() {
        return "RegisterRequest[clinicName=" + clinicName + "]";
    }
}
