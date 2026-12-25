package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.InvitationStatus;
import com.creneaulibre.backend.domain.StaffInvitation;
import com.creneaulibre.backend.domain.UserRole;
import java.time.Instant;

public record PublicInvitationResponse(
        String clinicName, String email, UserRole role, InvitationStatus status, Instant expiresAt) {

    /** @param now used for the effective status */
    public static PublicInvitationResponse from(StaffInvitation invitation, Instant now) {
        return new PublicInvitationResponse(invitation.getClinic().getName(), invitation.getEmail(),
                invitation.getRole(), invitation.statusAt(now), invitation.getExpiresAt());
    }
}
