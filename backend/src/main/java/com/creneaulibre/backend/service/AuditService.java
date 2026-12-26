package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.AuditAction;
import com.creneaulibre.backend.domain.AuditEntityType;
import com.creneaulibre.backend.domain.AuditLog;
import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.dto.AuditLogDto;
import com.creneaulibre.backend.dto.AuditLogPageResponse;
import com.creneaulibre.backend.repository.AuditLogRepository;
import com.creneaulibre.backend.repository.UserRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Append-only audit log of the clinics. A log is written in the transaction of the operation it describes, which is
 * therefore mandatory: both are committed, or neither is.
 *
 * <p>The metadata must never contain a secret (password, token, or link containing one) nor any patient data.
 */
@Service
public class AuditService {

    private final AuditLogRepository logs;
    private final UserRepository users;
    private final ObjectMapper json;
    private final Clock clock;

    public AuditService(AuditLogRepository logs, UserRepository users, ObjectMapper json, Clock clock) {
        this.logs = logs;
        this.users = users;
        this.json = json;
        this.clock = clock;
    }

    /** Records an operation of the signed-in user, or of nobody outside an authenticated request. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Long clinicId, AuditAction action, AuditEntityType entityType, Long entityId,
            Map<String, Object> metadata) {
        recordAs(currentUser(), clinicId, action, entityType, entityId, metadata);
    }

    /** Same as {@link #record}, for public requests whose author is known by other means. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordAs(User actor, Long clinicId, AuditAction action, AuditEntityType entityType, Long entityId,
            Map<String, Object> metadata) {
        logs.save(new AuditLog(
                clinicId, actor, action, entityType, entityId, write(metadata), clock.instant()));
    }

    /**
     * Most recent first. A null filter is ignored.
     *
     * @param from inclusive
     * @param to inclusive
     */
    @Transactional(readOnly = true)
    public AuditLogPageResponse search(Long clinicId, String action, String entityType, Instant from, Instant to,
            int page, int size) {
        Page<AuditLog> found = logs.search(clinicId, action, entityType, from, to, PageRequest.of(page, size));
        return new AuditLogPageResponse(
                found.map(log -> AuditLogDto.from(log, read(log.getMetadataJson()))).getContent(),
                page, size, found.getTotalElements(), found.getTotalPages());
    }

    /** Read from the database: the claims of the token may be outdated. */
    private User currentUser() {
        return SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken jwt
                ? users.findById(Long.valueOf(jwt.getToken().getSubject())).orElse(null)
                : null;
    }

    private String write(Map<String, Object> metadata) {
        if (metadata.isEmpty()) {
            return null;
        }
        try {
            return json.writeValueAsString(metadata);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Audit metadata cannot be written as JSON", e);
        }
    }

    private JsonNode read(String metadata) {
        if (metadata == null) {
            return null;
        }
        try {
            return json.readTree(metadata);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored audit metadata is not valid JSON", e);
        }
    }
}
