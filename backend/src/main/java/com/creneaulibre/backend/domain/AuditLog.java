package com.creneaulibre.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.hibernate.annotations.Immutable;

/**
 * One recorded operation, never modified afterwards. The action, the entity type and the role are plain texts, so that
 * old logs stay readable even if these enumerations change.
 */
@Entity
@Immutable
@Table(name = "audit_logs")
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long clinicId;

    /** Null without a signed-in user, and once the user is deleted; the email and the role are then kept. */
    private Long actorUserId;

    private String actorEmail;

    @Column(length = 32)
    private String actorRole;

    @Column(nullable = false, length = 64)
    private String action;

    @Column(nullable = false, length = 64)
    private String entityType;

    private Long entityId;

    /** JSON object, or null. */
    @Column(length = 65_535)
    private String metadataJson;

    @Column(nullable = false)
    private Instant createdAt;

    protected AuditLog() {
    }

    /**
     * @param actor null without a signed-in user
     * @param metadataJson null without metadata
     * @param createdAt truncated to the second, the precision of the column on MySQL
     */
    public AuditLog(Long clinicId, User actor, AuditAction action, AuditEntityType entityType, Long entityId,
            String metadataJson, Instant createdAt) {
        this.clinicId = clinicId;
        if (actor != null) {
            this.actorUserId = actor.getId();
            this.actorEmail = actor.getEmail();
            this.actorRole = actor.getRole().name();
        }
        this.action = action.name();
        this.entityType = entityType.name();
        this.entityId = entityId;
        this.metadataJson = metadataJson;
        this.createdAt = createdAt.truncatedTo(ChronoUnit.SECONDS);
    }

    public Long getId() {
        return id;
    }

    public Long getClinicId() {
        return clinicId;
    }

    public Long getActorUserId() {
        return actorUserId;
    }

    public String getActorEmail() {
        return actorEmail;
    }

    public String getActorRole() {
        return actorRole;
    }

    public String getAction() {
        return action;
    }

    public String getEntityType() {
        return entityType;
    }

    public Long getEntityId() {
        return entityId;
    }

    public String getMetadataJson() {
        return metadataJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
