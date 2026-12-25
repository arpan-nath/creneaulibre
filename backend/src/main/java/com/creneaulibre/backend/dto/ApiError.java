package com.creneaulibre.backend.dto;

/** Format unique de toutes les réponses d'erreur de l'API. */
public record ApiError(String code, String message) {
}
