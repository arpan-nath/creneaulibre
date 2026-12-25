package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.InvitationStatus;
import com.creneaulibre.backend.domain.StaffInvitation;
import com.creneaulibre.backend.domain.UserRole;
import java.time.Instant;

/** For owners only: the link contains the token of the invitation. */
public record StaffInvitationDto(
        Long id,
        String email,
        UserRole role,
        InvitationStatus status,
        String inviteUrl,
        Instant expiresAt,
        Instant createdAt) {

    /** @param now used for the effective status */
    public static StaffInvitationDto from(StaffInvitation invitation, String inviteUrl, Instant now) {
        return new StaffInvitationDto(
                invitation.getId(),
                invitation.getEmail(),
                invitation.getRole(),
                invitation.statusAt(now),
                inviteUrl,
                invitation.getExpiresAt(),
                invitation.getCreatedAt());
    }
}
