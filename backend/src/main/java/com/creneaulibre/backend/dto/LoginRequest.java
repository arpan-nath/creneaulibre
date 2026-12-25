package com.creneaulibre.backend.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.Locale;

public record LoginRequest(
        @NotBlank(message = "le courriel est obligatoire") String email,
        @NotBlank(message = "le mot de passe est obligatoire") String password) {

    public LoginRequest {
        email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    /** Ne pas journaliser les identifiants. */
    @Override
    public String toString() {
        return "LoginRequest[]";
    }
}
