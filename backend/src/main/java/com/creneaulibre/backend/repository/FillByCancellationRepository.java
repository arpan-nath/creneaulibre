package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.service.FillByCancellationCalculator.Cancellation;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Cancellations of slots since the start of the window, with the start of the appointment, whether a waitlist offer
 * claimed it, and the time zone of the clinic. Reads no patient data and no clinic name.
 *
 * <p>A cancellation is the {@code SLOT_CANCELLED} audit entry written in the transaction of the cancellation. A slot is
 * cancelled at most once: only a booked slot can be cancelled, and a slot never becomes booked again.
 */
@Repository
public class FillByCancellationRepository {

    private static final Calendar UTC = Calendar.getInstance(TimeZone.getTimeZone("UTC"));

    private final JdbcTemplate jdbc;

    public FillByCancellationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Cancellation> findCancellationsSince(Instant since, Instant now) {
        return jdbc.query("""
                SELECT a.created_at AS cancelled_at, s.starts_at, c.timezone,
                       CASE WHEN s.status = 'CLAIMED' THEN 1 ELSE 0 END AS filled,
                       CASE WHEN EXISTS (SELECT 1 FROM slot_offers o WHERE o.slot_id = s.id) THEN 1 ELSE 0 END AS has_offer
                FROM audit_logs a
                JOIN slots s ON s.id = a.entity_id AND s.clinic_id = a.clinic_id
                JOIN clinics c ON c.id = a.clinic_id
                WHERE a.action = 'SLOT_CANCELLED' AND a.entity_type = 'SLOT'
                  AND a.created_at >= ? AND a.created_at < ?
                  AND c.is_demo = FALSE
                  AND NOT EXISTS (
                      SELECT 1 FROM audit_logs newer
                      WHERE newer.clinic_id = a.clinic_id AND newer.entity_type = 'SLOT'
                        AND newer.entity_id = a.entity_id AND newer.action = 'SLOT_CANCELLED'
                        AND newer.created_at < ?
                        AND (newer.created_at > a.created_at
                             OR (newer.created_at = a.created_at AND newer.id > a.id)))""",
                (rs, row) -> new Cancellation(
                        instant(rs.getTimestamp("cancelled_at", utc())),
                        instant(rs.getTimestamp("starts_at", utc())),
                        rs.getInt("filled") == 1,
                        rs.getString("timezone"),
                        rs.getInt("has_offer") == 1),
                Timestamp.from(since), Timestamp.from(now), Timestamp.from(now));
    }

    private static Calendar utc() {
        return (Calendar) UTC.clone();
    }

    private static Instant instant(Timestamp value) {
        return value.toInstant();
    }
}
