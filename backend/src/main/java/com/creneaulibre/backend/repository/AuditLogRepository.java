package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.AuditLog;
import java.time.Instant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** Append-only: deliberately not a JpaRepository, which could also delete. */
public interface AuditLogRepository extends Repository<AuditLog, Long> {

    AuditLog save(AuditLog log);

    /** Most recent first. Each filter is ignored when null; both dates are inclusive. */
    @Query("""
            select a from AuditLog a
            where a.clinicId = :clinicId
                and (:action is null or a.action = :action)
                and (:entityType is null or a.entityType = :entityType)
                and (:start is null or a.createdAt >= :start)
                and (:end is null or a.createdAt <= :end)
            order by a.createdAt desc, a.id desc
            """)
    Page<AuditLog> search(Long clinicId, String action, String entityType, Instant start, Instant end,
            Pageable pageable);
}
