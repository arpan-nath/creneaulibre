package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.UserRole;

public record AuthResponse(
        String token, Long clinicId, String clinicSlug, String clinicName, String email, UserRole role) {
}
