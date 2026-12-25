package com.creneaulibre.backend.service;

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

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
