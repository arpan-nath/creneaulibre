package com.creneaulibre.backend.web;

import com.creneaulibre.backend.config.ConnectionFailures;
import com.creneaulibre.backend.consent.OptOutNotRecordedException;
import com.creneaulibre.backend.consent.OptOutTimeoutException;
import com.creneaulibre.backend.consent.UnsubscriptionNotConfirmedException;
import com.creneaulibre.backend.dto.ApiError;
import com.creneaulibre.backend.notification.DeliveryStatusNotRecordedException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Erreurs génériques, quand seul le statut HTTP est connu. */
final class StatusErrors {

    private static final ApiError SERVICE_BUSY =
            new ApiError("SERVICE_BUSY", "Service momentanément occupé, réessayez dans quelques secondes.");
    private static final String RETRY_AFTER_SECONDS = "2";

    private StatusErrors() {
    }

    /**
     * No database connection in time, or an opt-out that could not be recorded or confirmed: the same request can
     * work later, and nothing is wrong with it.
     */
    static boolean isBusy(Throwable error) {
        return error instanceof OptOutTimeoutException || error instanceof OptOutNotRecordedException
                || error instanceof DeliveryStatusNotRecordedException
                || error instanceof UnsubscriptionNotConfirmedException
                || ConnectionFailures.isPoolTimeout(error);
    }

    static ResponseEntity<ApiError> busy() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                .contentType(MediaType.APPLICATION_JSON)
                .body(SERVICE_BUSY);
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
