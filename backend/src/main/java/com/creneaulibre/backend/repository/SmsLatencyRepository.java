package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.service.SmsLatencyCalculator.Sample;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads only timestamps of delivered SMS rows for aggregate latency metrics: never any patient data. */
@Repository
public class SmsLatencyRepository {

    private final JdbcTemplate jdbc;

    public SmsLatencyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Sample> findDeliveredSmsSince(Instant since) {
        LocalDateTime cutoff = LocalDateTime.ofInstant(since, ZoneOffset.UTC);
        return jdbc.query("""
                SELECT created_at, provider_accepted_at, delivered_at
                FROM notification_outbox
                WHERE channel = 'SMS'
                  AND delivery_status = 'DELIVERED'
                  AND delivered_at IS NOT NULL
                  AND delivered_at >= ?""",
                (rs, row) -> new Sample(
                        toInstant(rs.getObject("created_at", LocalDateTime.class)),
                        toInstant(rs.getObject("provider_accepted_at", LocalDateTime.class)),
                        toInstant(rs.getObject("delivered_at", LocalDateTime.class))),
                cutoff);
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
