package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.AuditLog;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;

/** @param metadata JSON object, or null */
public record AuditLogDto(
        Long id,
        String action,
        String entityType,
        Long entityId,
        Long actorUserId,
        String actorEmail,
        String actorRole,
        JsonNode metadata,
        Instant createdAt) {

    public static AuditLogDto from(AuditLog log, JsonNode metadata) {
        return new AuditLogDto(log.getId(), log.getAction(), log.getEntityType(), log.getEntityId(),
                log.getActorUserId(), log.getActorEmail(), log.getActorRole(), metadata, log.getCreatedAt());
    }
}
