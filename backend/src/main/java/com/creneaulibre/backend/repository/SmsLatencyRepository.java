package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.service.SmsLatencyCalculator.Sample;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads only statuses and timestamps of the SMS rows with a final status, created since the start of the window, for
 * aggregate latency metrics: never any patient data.
 */
@Repository
public class SmsLatencyRepository {

    private final JdbcTemplate jdbc;

    public SmsLatencyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Sample> findFinalSmsSince(Instant since) {
        LocalDateTime cutoff = LocalDateTime.ofInstant(since, ZoneOffset.UTC);
        return jdbc.query("""
                SELECT status, delivery_status, created_at, provider_accepted_at, delivered_at
                FROM notification_outbox
                WHERE channel = 'SMS'
                  AND created_at >= ?
                  AND (delivery_status IN ('DELIVERED', 'UNDELIVERED', 'FAILED')
                       OR (status = 'FAILED' AND (delivery_status IS NULL OR delivery_status <> 'DELIVERED')))""",
                (rs, row) -> new Sample(
                        "DELIVERED".equals(rs.getString("delivery_status")),
                        toInstant(rs.getObject("created_at", LocalDateTime.class)),
                        toInstant(rs.getObject("provider_accepted_at", LocalDateTime.class)),
                        toInstant(rs.getObject("delivered_at", LocalDateTime.class))),
                cutoff);
    }

    /** SMS rows that the reconciliation gave up, without a final status. Read from the database, all windows. */
    public long countUnresolvedDeliveries() {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM notification_outbox
                WHERE channel = 'SMS' AND delivery_unresolved_at IS NOT NULL""", Long.class);
        return count == null ? 0 : count;
    }

    private static Instant toInstant(LocalDateTime value) {

        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
