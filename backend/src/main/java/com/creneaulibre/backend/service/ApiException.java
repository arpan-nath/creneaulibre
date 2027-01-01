package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.ContactChannel;
import org.springframework.http.HttpStatus;

/** Refus métier, renvoyé au client sous la forme { code, message }. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static ApiException serviceNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "SERVICE_NOT_FOUND", "Service introuvable.");
    }

    /** Code générique du contrat v1.2 ; {@code message} précise la ressource. */
    public static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }

    public static ApiException emailAlreadyExists() {
        return new ApiException(HttpStatus.CONFLICT, "EMAIL_ALREADY_EXISTS", "Ce courriel est déjà utilisé.");
    }

    /** When a clinic enters a contact without attesting the consent of the patient. */
    public static ApiException consentRequired() {
        return new ApiException(HttpStatus.BAD_REQUEST, "CONSENT_REQUIRED",
                "Le consentement du patient doit être confirmé pour chaque moyen de contact saisi.");
    }

    /** When a contact cannot be normalized, and could therefore not be compared with the opt-outs. */
    public static ApiException invalidContact(ContactChannel channel) {
        return switch (channel) {
            case SMS -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CONTACT",
                    "Le téléphone du patient est invalide.");
            case EMAIL -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CONTACT",
                    "Le courriel du patient est invalide.");
        };
    }

    /** For an accepted or revoked invitation. */
    public static ApiException invitationAlreadyUsed() {
        return new ApiException(HttpStatus.CONFLICT, "INVITATION_ALREADY_USED",
                "Cette invitation a déjà été utilisée ou révoquée.");
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
