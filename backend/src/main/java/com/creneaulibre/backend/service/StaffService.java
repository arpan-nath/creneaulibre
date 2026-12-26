package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.AuditAction;
import com.creneaulibre.backend.domain.AuditEntityType;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.InvitationStatus;
import com.creneaulibre.backend.domain.StaffInvitation;
import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.domain.UserRole;
import com.creneaulibre.backend.dto.InviteStaffRequest;
import com.creneaulibre.backend.dto.StaffInvitationDto;
import com.creneaulibre.backend.dto.StaffMemberDto;
import com.creneaulibre.backend.dto.StaffResponse;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.StaffInvitationRepository;
import com.creneaulibre.backend.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Team of a clinic. Except for the list, SecurityConfig reserves these operations to owners. */
@Service
public class StaffService {

    private static final Duration INVITATION_VALIDITY = Duration.ofDays(7);

    private final ClinicRepository clinics;
    private final UserRepository users;
    private final StaffInvitationRepository invitations;
    private final PublicLinks links;
    private final AuditService audit;
    private final Clock clock;

    public StaffService(ClinicRepository clinics, UserRepository users, StaffInvitationRepository invitations,
            PublicLinks links, AuditService audit, Clock clock) {
        this.clinics = clinics;
        this.users = users;
        this.invitations = invitations;
        this.links = links;
        this.audit = audit;
        this.clock = clock;
    }

    /** @param withInvitations false for STAFF callers, who must never see the invitation tokens */
    @Transactional(readOnly = true)
    public StaffResponse list(Long clinicId, boolean withInvitations) {
        Instant now = clock.instant();
        List<StaffMemberDto> members = users.findByClinicIdOrderById(clinicId).stream()
                .map(StaffMemberDto::from)
                .toList();
        List<StaffInvitationDto> sent = withInvitations
                ? invitations.findByClinicIdOrderByIdDesc(clinicId).stream().map(i -> toDto(i, now)).toList()
                : List.of();
        return new StaffResponse(members, sent);
    }

    /**
     * The lock on the clinic serializes its invitations: the second of two identical requests sees the invitation of
     * the first one. This requires READ_COMMITTED, as in {@link PublicWaitlistService#join}.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StaffInvitationDto invite(Long clinicId, InviteStaffRequest request) {
        Clinic clinic = clinics.findByIdForUpdate(clinicId)
                .orElseThrow(() -> ApiException.notFound("Clinique introuvable."));
        if (users.existsByEmail(request.email())) {
            throw ApiException.emailAlreadyExists();
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        if (invitations.existsByClinicIdAndEmailAndStatusAndExpiresAtAfter(
                clinicId, request.email(), InvitationStatus.PENDING, now)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITATION_ALREADY_PENDING",
                    "Une invitation est déjà en attente pour ce courriel.");
        }
        StaffInvitation invitation = invitations.save(new StaffInvitation(
                clinic, request.email(), RandomTokens.next(), now, now.plus(INVITATION_VALIDITY)));
        audit.record(clinicId, AuditAction.STAFF_INVITED, AuditEntityType.STAFF_INVITATION, invitation.getId(),
                Map.of("invitedEmail", invitation.getEmail(), "role", invitation.getRole()));
        return toDto(invitation, now);
    }

    /**
     * Idempotent: only the first call is recorded in the audit log. An expired invitation can be revoked too; an
     * accepted one cannot, as it has become a member, to be removed with {@link #removeMember}.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void revoke(Long clinicId, Long invitationId) {
        StaffInvitation invitation = invitations.findByIdAndClinicIdForUpdate(invitationId, clinicId)
                .orElseThrow(() -> ApiException.notFound("Invitation introuvable."));
        if (invitation.getStatus() == InvitationStatus.ACCEPTED) {
            throw ApiException.invitationAlreadyUsed();
        }
        if (invitation.getStatus() == InvitationStatus.REVOKED) {
            return;
        }
        invitation.revoke();
        audit.record(clinicId, AuditAction.STAFF_INVITATION_REVOKED, AuditEntityType.STAFF_INVITATION, invitationId,
                Map.of("invitedEmail", invitation.getEmail()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void removeMember(Long clinicId, Long userId, Long callerId) {
        User member = users.findByIdAndClinicIdForUpdate(userId, clinicId)
                .orElseThrow(() -> ApiException.notFound("Membre introuvable."));
        if (member.getRole() == UserRole.OWNER || member.getId().equals(callerId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_REQUEST",
                    "Seul un membre du personnel, autre que vous-même, peut être retiré.");
        }
        users.delete(member);
        audit.record(clinicId, AuditAction.STAFF_REMOVED, AuditEntityType.USER, userId,
                Map.of("removedEmail", member.getEmail(), "removedRole", member.getRole()));
    }

    private StaffInvitationDto toDto(StaffInvitation invitation, Instant now) {
        return StaffInvitationDto.from(invitation, links.inviteUrl(invitation.getToken()), now);
    }
}
