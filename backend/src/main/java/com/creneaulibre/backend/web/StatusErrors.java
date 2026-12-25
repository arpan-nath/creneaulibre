package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.ApiError;
import org.springframework.http.HttpStatusCode;

/** Erreurs génériques, quand seul le statut HTTP est connu. */
final class StatusErrors {

    private StatusErrors() {
    }

    static ApiError of(HttpStatusCode status) {
        return switch (status.value()) {
            case 404 -> new ApiError("NOT_FOUND", "Ressource introuvable.");
            case 405 -> new ApiError("METHOD_NOT_ALLOWED", "Méthode HTTP non autorisée.");
            case 406 -> new ApiError("NOT_ACCEPTABLE", "Seul le format application/json est disponible.");
            case 415 -> new ApiError("UNSUPPORTED_MEDIA_TYPE", "Le corps doit être au format application/json.");
            default -> status.is4xxClientError()
                    ? new ApiError("BAD_REQUEST", "Requête invalide.")
                    : new ApiError("INTERNAL_ERROR", "Erreur interne.");
        };
    }
}
