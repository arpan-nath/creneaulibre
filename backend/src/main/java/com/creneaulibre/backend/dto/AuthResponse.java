package com.creneaulibre.backend.dto;

public record AuthResponse(String token, Long clinicId, String email) {
}
