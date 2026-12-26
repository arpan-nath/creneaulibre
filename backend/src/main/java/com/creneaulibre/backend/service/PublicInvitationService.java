package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.AuditAction;
import com.creneaulibre.backend.domain.AuditEntityType;
import com.creneaulibre.backend.domain.StaffInvitation;
import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.dto.AcceptInvitationRequest;
import com.creneaulibre.backend.dto.AuthResponse;
import com.creneaulibre.backend.dto.PublicInvitationResponse;
import com.creneaulibre.backend.repository.StaffInvitationRepository;
import com.creneaulibre.backend.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Invitation page, and creation of the account of the invited person. */
@Service
public class PublicInvitationService {

    private final StaffInvitationRepository invitations;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuthService auth;
    private final AuditService audit;
    private final Clock clock;

    public PublicInvitationService(StaffInvitationRepository invitations, UserRepository users,
            PasswordEncoder passwordEncoder, AuthService auth, AuditService audit, Clock clock) {
        this.invitations = invitations;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.auth = auth;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PublicInvitationResponse get(String token) {
        return invitations.findByToken(token)
                .map(invitation -> PublicInvitationResponse.from(invitation, clock.instant()))
                .orElseThrow(PublicInvitationService::notFound);
    }

    /**
     * Creates the account and closes the invitation, all or nothing. The lock on the invitation serializes concurrent
     * calls: only the first one succeeds, the others find it already accepted.
     *
     * <p>Errors, in order: unknown, already used (even if it has expired since), expired, email already registered.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AuthResponse accept(String token, AcceptInvitationRequest request) {
        StaffInvitation invitation = invitations.findByTokenForUpdate(token)
                .orElseThrow(PublicInvitationService::notFound);
        // Read after the wait for the lock, which may have been long.
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        switch (invitation.statusAt(now)) {
            case ACCEPTED, REVOKED -> throw ApiException.invitationAlreadyUsed();
            case EXPIRED -> throw new ApiException(
                    HttpStatus.GONE, "INVITATION_EXPIRED", "Cette invitation a expiré.");
            case PENDING -> { }
        }
        if (users.existsByEmail(invitation.getEmail())) {
            throw ApiException.emailAlreadyExists();
        }
        User member;
        try {
            member = users.saveAndFlush(new User(invitation.getClinic(), invitation.getEmail(),
                    passwordEncoder.encode(request.password()), invitation.getRole()));
        } catch (DataIntegrityViolationException e) {
            // The UNIQUE constraint decides against a simultaneous registration, or an invitation of another clinic.
            throw ApiException.emailAlreadyExists();
        }
        invitation.accept(now);
        // The request is public: its author is the new member.
        audit.recordAs(member, invitation.getClinic().getId(), AuditAction.STAFF_INVITATION_ACCEPTED,
                AuditEntityType.STAFF_INVITATION, invitation.getId(), Map.of());
        return auth.openSession(member);
    }

    private static ApiException notFound() {
        return ApiException.notFound("Invitation introuvable.");
    }
}
