package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.domain.UserRole;
import java.time.Instant;

public record StaffMemberDto(Long id, String email, UserRole role, Instant createdAt) {

    public static StaffMemberDto from(User user) {
        return new StaffMemberDto(user.getId(), user.getEmail(), user.getRole(), user.getCreatedAt());
    }
}
