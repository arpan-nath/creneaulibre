package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {
        "app.admin.stats-token=" + AdminStatsSmsLatencyApiTest.ADMIN_TOKEN,
        "app.rate-limit.enabled=false"
})
class AdminStatsSmsLatencyApiTest extends ApiTestSupport {

    static final String ADMIN_TOKEN = "0123456789abcdef0123456789abcdef";

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void returnsSmsLatencyAggregatesFor7dAnd30dWindowsWithNoPii() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        // Test clock is fixed at 2027-01-15T12:00:00Z.
        // Insert 3 delivered SMS rows inside 7d window + 1 delivered SMS 15 days ago (only in 30d)
        // + 1 undelivered SMS (excluded) + 1 delivered EMAIL (excluded).
        insertOutbox(clinic.clinicId(), 101L, "SMS", "DELIVERED",
                "2027-01-14 12:00:00", "2027-01-14 12:00:01.000000", "2027-01-14 12:00:05.000000"); // total 5000, q 1000, c 4000
        insertOutbox(clinic.clinicId(), 102L, "SMS", "DELIVERED",
                "2027-01-14 13:00:00", "2027-01-14 13:00:02.000000", "2027-01-14 13:00:12.000000"); // total 12000, q 2000, c 10000
        insertOutbox(clinic.clinicId(), 103L, "SMS", "DELIVERED",
                "2027-01-14 14:00:00", "2027-01-14 14:00:05.000000", "2027-01-14 14:00:40.000000"); // total 40000, q 5000, c 35000 (>30s)
        // 15 days ago -> excluded from 7d, included in 30d (total 8000, q 1500, c 6500)
        insertOutbox(clinic.clinicId(), 104L, "SMS", "DELIVERED",
                "2026-12-31 12:00:00", "2026-12-31 12:00:01.500000", "2026-12-31 12:00:08.000000");
        // Undelivered SMS -> a final status: counted in under30sPct and failedPct
        insertOutbox(clinic.clinicId(), 105L, "SMS", "UNDELIVERED",
                "2027-01-14 15:00:00", "2027-01-14 15:00:01.000000", null);
        // Delivered EMAIL -> excluded
        insertOutbox(clinic.clinicId(), 106L, "EMAIL", "DELIVERED",
                "2027-01-14 16:00:00", "2027-01-14 16:00:01.000000", "2027-01-14 16:00:02.000000");

        // Default window: 7d -> 3 delivered [5000, 12000, 40000] + 1 undelivered = 4 final; under30s = 2/4 = 50.0%
        // n=3: p50 -> index ceil(1.5)-1 = 1 (12000); p95 -> index ceil(2.85)-1 = 2 (40000)
        String body7d = mockMvc.perform(get("/api/admin/stats").header("X-Admin-Token", ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.smsLatency.window").value("7d"))
                .andExpect(jsonPath("$.smsLatency.count").value(3))
                .andExpect(jsonPath("$.smsLatency.p50Ms").value(12000))
                .andExpect(jsonPath("$.smsLatency.p95Ms").value(40000))
                .andExpect(jsonPath("$.smsLatency.under30sPct").value(50.0))
                .andExpect(jsonPath("$.smsLatency.failedPct").value(25.0))
                .andExpect(jsonPath("$.smsLatency.queueP50Ms").value(2000))
                .andExpect(jsonPath("$.smsLatency.queueP95Ms").value(5000))
                .andExpect(jsonPath("$.smsLatency.carrierP50Ms").value(10000))
                .andExpect(jsonPath("$.smsLatency.carrierP95Ms").value(35000))
                .andReturn().getResponse().getContentAsString();

        assertThat(body7d).doesNotContain("patient", "phone");

        // 30d window -> 4 delivered [5000, 8000, 12000, 40000] + 1 undelivered = 5 final; under30s = 3/5 = 60.0%
        // n=4: p50 -> index ceil(2.0)-1 = 1 (8000); p95 -> index ceil(3.8)-1 = 3 (40000)
        mockMvc.perform(get("/api/admin/stats").param("window", "30d").header("X-Admin-Token", ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.smsLatency.window").value("30d"))
                .andExpect(jsonPath("$.smsLatency.count").value(4))
                .andExpect(jsonPath("$.smsLatency.p50Ms").value(8000))
                .andExpect(jsonPath("$.smsLatency.p95Ms").value(40000))
                .andExpect(jsonPath("$.smsLatency.under30sPct").value(60.0))
                .andExpect(jsonPath("$.smsLatency.failedPct").value(20.0))
                .andExpect(jsonPath("$.smsLatency.queueP50Ms").value(1500))
                .andExpect(jsonPath("$.smsLatency.carrierP50Ms").value(6500));

        // Invalid window -> 400 INVALID_PARAMETER
        mockMvc.perform(get("/api/admin/stats").param("window", "90d").header("X-Admin-Token", ADMIN_TOKEN))
                .andExpect(error(400, "INVALID_PARAMETER"));
    }

    /** m7: created_at keeps microseconds, so 30.001 s is not counted as under 30 s. */
    @Test
    void measuresFromTheCreationToTheMicrosecond() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        insertOutbox(clinic.clinicId(), 201L, "SMS", "DELIVERED",
                "2027-01-14 12:00:00.000000", "2027-01-14 12:00:01.000000", "2027-01-14 12:00:30.001000");

        mockMvc.perform(get("/api/admin/stats").header("X-Admin-Token", ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.smsLatency.count").value(1))
                .andExpect(jsonPath("$.smsLatency.p50Ms").value(30001))
                .andExpect(jsonPath("$.smsLatency.under30sPct").value(0.0))
                .andExpect(jsonPath("$.smsLatency.failedPct").value(0.0));
    }


    /** MAJ-3: unresolved SMS are counted from the database, over all windows. */
    @Test
    void countsUnresolvedDeliveriesFromTheDatabase() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        insertOutbox(clinic.clinicId(), 301L, "SMS", "ACCEPTED",
                "2026-11-01 12:00:00", "2026-11-01 12:00:01.000000", null);
        jdbc.update("UPDATE notification_outbox SET delivery_unresolved_at = '2026-11-01 13:00:00' WHERE offer_id = 301");

        mockMvc.perform(get("/api/admin/stats").header("X-Admin-Token", ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.smsLatency.unresolvedCount").value(1));
        mockMvc.perform(get("/api/admin/stats").param("window", "30d").header("X-Admin-Token", ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.smsLatency.unresolvedCount").value(1));
    }

    private void insertOutbox(long clinicId, long offerId, String channel, String deliveryStatus,
            String createdAt, String acceptedAt, String deliveredAt) {
        jdbc.update("""
                INSERT INTO notification_outbox
                    (offer_id, clinic_id, channel, status, attempt_count, next_attempt_at,
                     provider_message_id, delivery_status, provider_accepted_at, delivered_at, created_at, updated_at)
                VALUES (?, ?, ?, 'SENT', 1, ?, ?, ?, ?, ?, ?, ?)""",
                offerId, clinicId, channel, createdAt, "SM" + offerId, deliveryStatus,
                acceptedAt, deliveredAt, createdAt, createdAt);
    }
}
