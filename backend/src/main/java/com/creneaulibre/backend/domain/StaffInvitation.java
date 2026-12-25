package com.creneaulibre.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Invitation to join the team of a clinic. Its token is the only secret needed to create the account. */
@Entity
@Table(name = "staff_invitations")
public class StaffInvitation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "clinic_id", nullable = false)
    private Clinic clinic;

    @Column(nullable = false)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserRole role = UserRole.STAFF;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, unique = true, length = 64)
    private String token;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InvitationStatus status = InvitationStatus.PENDING;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant acceptedAt;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected StaffInvitation() {
    }

    /** A pending STAFF invitation. The dates must be truncated to seconds, the precision of their columns. */
    public StaffInvitation(Clinic clinic, String email, String token, Instant createdAt, Instant expiresAt) {
        this.clinic = clinic;
        this.email = email;
        this.token = token;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    /** Effective status: nothing updates the stored one when a pending invitation expires. */
    public InvitationStatus statusAt(Instant now) {
        return status == InvitationStatus.PENDING && !now.isBefore(expiresAt) ? InvitationStatus.EXPIRED : status;
    }

    /** To be called with the row locked. */
    public void accept(Instant now) {
        if (statusAt(now) != InvitationStatus.PENDING) {
            throw new IllegalStateException("Invitation cannot be accepted, status: " + statusAt(now));
        }
        this.status = InvitationStatus.ACCEPTED;
        this.acceptedAt = now;
    }

    /** To be called with the row locked. */
    public void revoke() {
        if (status == InvitationStatus.ACCEPTED) {
            throw new IllegalStateException("An accepted invitation cannot be revoked");
        }
        this.status = InvitationStatus.REVOKED;
    }

    public Long getId() {
        return id;
    }

    public Clinic getClinic() {
        return clinic;
    }

    public String getEmail() {
        return email;
    }

    public UserRole getRole() {
        return role;
    }

    public String getToken() {
        return token;
    }

    public InvitationStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
