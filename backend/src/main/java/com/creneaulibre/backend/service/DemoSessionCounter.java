package com.creneaulibre.backend.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Anonymous count of the demos opened per day, kept after the demo clinics are deleted. */
@Component
public class DemoSessionCounter {

    /** Time zone of the days, whatever the one of the server. */
    static final ZoneId ZONE = ZoneId.of("America/Toronto");

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public DemoSessionCounter(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Counts one more demo today. Atomic, and part of the current transaction if there is one. */
    public void increment() {
        jdbc.update("""
                INSERT INTO demo_session_daily (`day`, sessions) VALUES (?, 1)
                ON DUPLICATE KEY UPDATE sessions = sessions + 1
                """, LocalDate.ofInstant(clock.instant(), ZONE));
    }

    /** @return the counts from the first to the last day, both inclusive; the days without any demo are absent */
    public Map<LocalDate, Integer> countsBetween(LocalDate first, LocalDate last) {
        Map<LocalDate, Integer> counts = new HashMap<>();
        jdbc.query("SELECT `day`, sessions FROM demo_session_daily WHERE `day` BETWEEN ? AND ?", row -> {
            counts.put(row.getObject("day", LocalDate.class), row.getInt("sessions"));
        }, first, last);
        return counts;
    }
}
