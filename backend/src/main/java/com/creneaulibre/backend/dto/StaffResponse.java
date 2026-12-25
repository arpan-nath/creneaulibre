package com.creneaulibre.backend.dto;

import java.util.List;

/** @param invitations always empty for STAFF callers */
public record StaffResponse(List<StaffMemberDto> members, List<StaffInvitationDto> invitations) {
}
