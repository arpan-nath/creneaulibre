package com.creneaulibre.backend.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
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

    /** Limite de l'algorithme BCrypt, en octets : au-delà, le mot de passe serait tronqué ou refusé. */
    private static final int BCRYPT_MAX_BYTES = 72;

    public RegisterRequest {
        clinicName = InputText.strip(clinicName);
        email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    @AssertTrue(message = "le mot de passe ne doit pas dépasser 72 octets")
    public boolean isPasswordWithinBcryptLimit() {
        return password == null || password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES;
    }

    /** Ne pas journaliser le mot de passe. */
    @Override
    public String toString() {
        return "RegisterRequest[clinicName=" + clinicName + "]";
    }
}
