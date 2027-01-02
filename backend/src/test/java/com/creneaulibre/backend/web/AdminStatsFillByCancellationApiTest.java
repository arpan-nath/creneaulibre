package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {
        "app.admin.stats-token=" + AdminStatsFillByCancellationApiTest.ADMIN_TOKEN,
        "app.rate-limit.enabled=false"
})
class AdminStatsFillByCancellationApiTest extends ApiTestSupport {

    static final String ADMIN_TOKEN = "0123456789abcdef0123456789abcdef";
    private static final DateTimeFormatter SQL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void countsFilledAndUnfilledCancellationsByHourAndLeadTime() throws Exception {
        Session clinic = register("Clinique Rosemont", "owner@rosemont.example");
        // 2027-01-14 15:00 UTC = 10:00 in Toronto. Lead 5 h, claimed by a waitlist offer.
        cancelled(clinic, "2027-01-14T15:00:00Z", Duration.ofHours(5), "CLAIMED");
        // Same hour, lead 3 h, not filled.
        cancelled(clinic, "2027-01-14T15:30:00Z", Duration.ofHours(3), "EXPIRED");
        // 2027-01-13 02:30 UTC = 21:30 the day before in Toronto. Lead 30 h, filled.
        cancelled(clinic, "2027-01-13T02:30:00Z", Duration.ofHours(30), "CLAIMED");
        // Lead 1 h, still open: not filled.
        cancelled(clinic, "2027-01-14T16:00:00Z", Duration.ofHours(1), "OPEN");
        // Cancelled after the start: not counted.
        cancelled(clinic, "2027-01-14T18:00:00Z", Duration.ofMinutes(-5), "EXPIRED");
        // Older than 7 days, inside 30 days.
        cancelled(clinic, "2027-01-01T15:00:00Z", Duration.ofHours(4), "CLAIMED");

        mockMvc.perform(get("/api/admin/stats").header("X-Admin-Token", ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fillByCancellation.window").value("7d"))
                .andExpect(jsonPath("$.fillByCancellation.totalCancelled").value(4))
                .andExpect(jsonPath("$.fillByCancellation.filled").value(2))
                .andExpect(jsonPath("$.fillByCancellation.unfilled").value(2))
                .andExpect(jsonPath("$.fillByCancellation.fillRatePct").value(50.0))
                .andExpect(jsonPath("$.fillByCancellation.fillRateGe2hPct").value(66.7))
                .andExpect(jsonPath("$.fillByCancellation.byHour.length()").value(24))
                .andExpect(jsonPath("$.fillByCancellation.byHour[10].cancelled").value(2))
                .andExpect(jsonPath("$.fillByCancellation.byHour[10].filled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byHour[21].cancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byHour[11].cancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byHour[3].cancelled").value(0))
                .andExpect(jsonPath("$.fillByCancellation.byHour[3].fillRatePct").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[0].bucket").value("LT_2H"))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[0].cancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[1].bucket").value("H2_6"))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[1].cancelled").value(2))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[1].filled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[3].bucket").value("GE_24H"))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[3].filled").value(1));

        mockMvc.perform(get("/api/admin/stats").param("window", "30d").header("X-Admin-Token", ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fillByCancellation.window").value("30d"))
                .andExpect(jsonPath("$.fillByCancellation.totalCancelled").value(5))
                .andExpect(jsonPath("$.fillByCancellation.filled").value(3));
    }

    @Test
    void theHourIsThatOfTheTimeZoneOfEachClinic() throws Exception {
        Session toronto = register("Clinique Toronto", "toronto@example.com");
        Session vancouver = register("Clinique Vancouver", "vancouver@example.com");
        jdbc.update("UPDATE clinics SET timezone = 'America/Vancouver' WHERE id = ?", vancouver.clinicId());
        // 05:30 UTC: 00:30 in Toronto, 22:30 the day before in Vancouver (UTC-7 since November 2026).
        cancelled(toronto, "2027-01-11T05:30:00Z", Duration.ofHours(5), "EXPIRED");
        cancelled(vancouver, "2027-01-11T05:30:00Z", Duration.ofHours(5), "CLAIMED");

        mockMvc.perform(get("/api/admin/stats").header("X-Admin-Token", ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fillByCancellation.byHour[0].cancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byHour[0].filled").value(0))
                .andExpect(jsonPath("$.fillByCancellation.byHour[22].cancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byHour[22].filled").value(1));
    }

    @Test
    void demoClinicsAreLeftOutAndNoClinicOrPatientIsNamed(CapturedOutput output) throws Exception {
        String unique = java.util.UUID.randomUUID().toString();
        String demoName = "DemoClinique" + unique;
        String realName = "RealClinique" + unique;
        String demoEmail = "demo-" + unique + "@example.com";
        String realEmail = "real-" + unique + "@example.com";
        String patientName = "Patient" + unique;
        java.util.List<Long> created = new java.util.ArrayList<>();
        int logStart = output.getAll().length();
        try {
            java.util.Map<String, com.fasterxml.jackson.databind.JsonNode> before = new java.util.LinkedHashMap<>();
            for (String window : java.util.List.of("7d", "30d")) {
                before.put(window, fillStats(window));
            }

            Session clinic = register(demoName, demoEmail);
            created.add(clinic.clinicId());
            long demoSlot = cancelled(clinic, "2027-01-14T15:00:00Z", Duration.ofHours(5), "CLAIMED");
            offer(clinic, demoSlot, "CLAIMED");

            Session other = register(realName, realEmail);
            created.add(other.clinicId());
            long realSlot = cancelled(other, "2027-01-14T15:00:00Z", Duration.ofHours(5), "EXPIRED");
            offer(other, realSlot, "EXPIRED");
            jdbc.update("UPDATE waitlist_entries SET patient_name = ? WHERE clinic_id IN (?, ?)",
                    patientName, clinic.clinicId(), other.clinicId());
            jdbc.update("UPDATE clinics SET is_demo = TRUE WHERE id = ?", clinic.clinicId());

            // The demo clinic was filled; only the unfilled cancellation of the real clinic is added.
            for (String window : java.util.List.of("7d", "30d")) {
                var previous = before.get(window);
                var after = fillStats(window);
                assertThat(after.get("totalCancelled").asLong() - previous.get("totalCancelled").asLong())
                        .as("cancelled in " + window).isEqualTo(1);
                assertThat(after.get("filled").asLong() - previous.get("filled").asLong())
                        .as("filled in " + window).isZero();
                assertThat(after.get("unfilled").asLong() - previous.get("unfilled").asLong())
                        .as("unfilled in " + window).isEqualTo(1);
                assertThat(after.get("eligibleCancelled").asLong() - previous.get("eligibleCancelled").asLong())
                        .as("eligible in " + window).isEqualTo(1);
                for (String section : java.util.List.of("byHour", "byLeadTime")) {
                    var previousBuckets = previous.get(section);
                    var afterBuckets = after.get(section);
                    assertThat(afterBuckets.size()).isEqualTo(previousBuckets.size());
                    for (int i = 0; i < afterBuckets.size(); i++) {
                        assertThat(afterBuckets.get(i).get("filled").asLong())
                                .as(section + "[" + i + "] filled in " + window)
                                .isEqualTo(previousBuckets.get(i).get("filled").asLong());
                    }
                }
                long hourDelta = after.get("byHour").get(10).get("cancelled").asLong()
                        - previous.get("byHour").get(10).get("cancelled").asLong();
                assertThat(hourDelta).as("10 h in " + window).isEqualTo(1);

                String fill = after.toString();
                assertThat(fill).doesNotContain(demoName, realName, demoEmail, realEmail, patientName, unique,
                        "Rosemont", "Plateau", "clinic", "patient", "@");
                for (long id : created) {
                    String slug = jdbc.queryForObject("SELECT slug FROM clinics WHERE id = ?", String.class, id);
                    assertThat(fill).doesNotContain(slug);
                }
            }
            String all = output.getAll();
            String logs = all.substring(Math.min(logStart, all.length()));
            assertThat(logs).doesNotContain("Patient", "Rosemont", demoName, realName, demoEmail, realEmail, patientName);
        } finally {
            for (long id : created) {
                jdbc.update("DELETE FROM slot_offers WHERE slot_id IN (SELECT id FROM slots WHERE clinic_id = ?)", id);
                jdbc.update("DELETE FROM slot_offers WHERE waitlist_entry_id IN"
                        + " (SELECT id FROM waitlist_entries WHERE clinic_id = ?)", id);
                jdbc.update("DELETE FROM slots WHERE clinic_id = ?", id);
                jdbc.update("DELETE FROM waitlist_entries WHERE clinic_id = ?", id);
                jdbc.update("DELETE FROM clinics WHERE id = ?", id);
            }
        }
    }

    private com.fasterxml.jackson.databind.JsonNode fillStats(String window) throws Exception {
        var fill = read(mockMvc.perform(get("/api/admin/stats").param("window", window)
                .header("X-Admin-Token", ADMIN_TOKEN)).andExpect(status().isOk())).get("fillByCancellation");
        assertThat(fill).isNotNull();
        return fill;
    }

    @Test
    void anInvalidWindowIsRefused() throws Exception {
        mockMvc.perform(get("/api/admin/stats").param("window", "14d").header("X-Admin-Token", ADMIN_TOKEN))
                .andExpect(error(400, "INVALID_PARAMETER"));
    }

    @Test
    void withoutAdminCredentialsNothingIsReturned() throws Exception {
        Session owner = register("Clinique Rosemont", "owner@rosemont.example");

        for (String window : java.util.List.of("7d", "30d")) {
            mockMvc.perform(get("/api/admin/stats").param("window", window))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.fillByCancellation").doesNotExist());
            mockMvc.perform(get("/api/admin/stats").param("window", window)
                            .header("Authorization", "Bearer " + owner.token()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andExpect(jsonPath("$.fillByCancellation").doesNotExist());
            mockMvc.perform(get("/api/admin/stats").param("window", window)
                            .header("X-Admin-Token", "fake-admin-token-0123456789abcdef"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andExpect(jsonPath("$.fillByCancellation").doesNotExist());
        }
        mockMvc.perform(get("/api/admin/stats"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aSlotWithTwoCancellationAuditsCountsOnceWithTheLatestOne() throws Exception {
        Session clinic = register("Clinique Rosemont", "owner@rosemont.example");
        // First audit: 2027-01-14 10:00 in Toronto, 8 h before the appointment.
        long slot = cancelled(clinic, "2027-01-14T15:00:00Z", Duration.ofHours(8), "CLAIMED");
        offer(clinic, slot, "CLAIMED");
        // Latest audit: 2027-01-14 14:00 in Toronto, 4 h before the appointment.
        audit(clinic, slot, "SLOT_CANCELLED", "2027-01-14T19:00:00Z");
        // Inserted later, but dated earlier: the time decides which audit is the latest.
        audit(clinic, slot, "SLOT_CANCELLED", "2027-01-14T16:00:00Z");
        // Same time as the latest: the highest audit id decides, and there is still one row.
        audit(clinic, slot, "SLOT_CANCELLED", "2027-01-14T19:00:00Z");

        stats()
                .andExpect(jsonPath("$.fillByCancellation.totalCancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.filled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.unfilled").value(0))
                .andExpect(jsonPath("$.fillByCancellation.eligibleCancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byHour[10].cancelled").value(0))
                .andExpect(jsonPath("$.fillByCancellation.byHour[11].cancelled").value(0))
                .andExpect(jsonPath("$.fillByCancellation.byHour[14].cancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byHour[14].filled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[1].cancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[1].eligibleCancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[2].cancelled").value(0));
    }

    @Test
    void anAuditAtOrAfterNowIsNotCounted() throws Exception {
        Session clinic = register("Clinique Rosemont", "owner@rosemont.example");
        long before = cancelled(clinic, NOW.minusSeconds(1).toString(), Duration.ofHours(3), "CLAIMED");
        offer(clinic, before, "CLAIMED");
        long atNow = cancelled(clinic, NOW.toString(), Duration.ofHours(3), "CLAIMED");
        offer(clinic, atNow, "CLAIMED");
        long future = cancelled(clinic, NOW.plus(Duration.ofHours(2)).toString(), Duration.ofHours(30), "EXPIRED");
        offer(clinic, future, "PENDING");

        for (String window : java.util.List.of("7d", "30d")) {
            mockMvc.perform(get("/api/admin/stats").param("window", window).header("X-Admin-Token", ADMIN_TOKEN))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.fillByCancellation.totalCancelled").value(1))
                    .andExpect(jsonPath("$.fillByCancellation.filled").value(1))
                    .andExpect(jsonPath("$.fillByCancellation.eligibleCancelled").value(1))
                    // NOW is 07:00 in Toronto.
                    .andExpect(jsonPath("$.fillByCancellation.byHour[6].cancelled").value(1))
                    .andExpect(jsonPath("$.fillByCancellation.byHour[7].cancelled").value(0))
                    .andExpect(jsonPath("$.fillByCancellation.byHour[9].cancelled").value(0))
                    .andExpect(jsonPath("$.fillByCancellation.byLeadTime[3].cancelled").value(0));
        }
    }

    private void audit(Session clinic, long slotId, String action, String at) {
        jdbc.update("""
                INSERT INTO audit_logs (clinic_id, action, entity_type, entity_id, created_at)
                VALUES (?, ?, 'SLOT', ?, ?)""", clinic.clinicId(), action, slotId, sql(Instant.parse(at)));
    }

    @Test
    void withoutAnyOfferTheEligibleRateIsNull() throws Exception {
        Session clinic = register("Clinique Rosemont", "owner@rosemont.example");
        cancelled(clinic, "2027-01-14T15:00:00Z", Duration.ofHours(5), "EXPIRED");

        stats()
                .andExpect(jsonPath("$.fillByCancellation.totalCancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.eligibleCancelled").value(0))
                .andExpect(jsonPath("$.fillByCancellation.fillRateGe2hPct").value(0.0))
                .andExpect(jsonPath("$.fillByCancellation.fillRateGe2hEligiblePct").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[1].eligibleCancelled").value(0));
    }

    @Test
    void aSlotWithOneOfferIsEligible() throws Exception {
        Session clinic = register("Clinique Rosemont", "owner@rosemont.example");
        long slot = cancelled(clinic, "2027-01-14T15:00:00Z", Duration.ofHours(2), "CLAIMED");
        offer(clinic, slot, "CLAIMED");

        stats()
                .andExpect(jsonPath("$.fillByCancellation.eligibleCancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.fillRateGe2hEligiblePct").value(100.0))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[1].eligibleCancelled").value(1));
    }

    @Test
    void aSlotWithSeveralOffersCountsOnce() throws Exception {
        Session clinic = register("Clinique Rosemont", "owner@rosemont.example");
        long slot = cancelled(clinic, "2027-01-14T15:00:00Z", Duration.ofHours(8), "CLAIMED");
        offer(clinic, slot, "EXPIRED");
        offer(clinic, slot, "CLAIMED");
        offer(clinic, slot, "SUPERSEDED");

        stats()
                .andExpect(jsonPath("$.fillByCancellation.totalCancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.eligibleCancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.fillRateGe2hEligiblePct").value(100.0))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[2].cancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[2].eligibleCancelled").value(1));
    }

    @Test
    void anOfferOnASlotCancelledLessThanTwoHoursAheadIsNotInTheEligibleTarget() throws Exception {
        Session clinic = register("Clinique Rosemont", "owner@rosemont.example");
        long late = cancelled(clinic, "2027-01-14T15:00:00Z", Duration.ofHours(2).minusSeconds(1), "CLAIMED");
        offer(clinic, late, "CLAIMED");

        stats()
                .andExpect(jsonPath("$.fillByCancellation.eligibleCancelled").value(0))
                .andExpect(jsonPath("$.fillByCancellation.fillRateGe2hEligiblePct").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[0].eligibleCancelled").value(1));

        long unfilled = cancelled(clinic, "2027-01-14T16:00:00Z", Duration.ofHours(30), "EXPIRED");
        offer(clinic, unfilled, "EXPIRED");
        long filled = cancelled(clinic, "2027-01-14T16:00:00Z", Duration.ofHours(3), "CLAIMED");
        offer(clinic, filled, "CLAIMED");
        cancelled(clinic, "2027-01-14T17:00:00Z", Duration.ofHours(3), "EXPIRED");
        cancelled(clinic, "2027-01-14T18:00:00Z", Duration.ofHours(7), "EXPIRED");

        stats()
                .andExpect(jsonPath("$.fillByCancellation.totalCancelled").value(5))
                .andExpect(jsonPath("$.fillByCancellation.eligibleCancelled").value(2))
                .andExpect(jsonPath("$.fillByCancellation.fillRateGe2hPct").value(25.0))
                .andExpect(jsonPath("$.fillByCancellation.fillRateGe2hEligiblePct").value(50.0))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[0].eligibleCancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[1].eligibleCancelled").value(1))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[2].eligibleCancelled").value(0))
                .andExpect(jsonPath("$.fillByCancellation.byLeadTime[3].eligibleCancelled").value(1));
    }

    @Test
    void aFutureAuditOfTheSameSlotDoesNotHideItsAuditInTheWindow() throws Exception {
        Session clinic = register("Clinique Rosemont", "owner@rosemont.example");
        // 2027-01-14 10:00 in Toronto, 8 h before the appointment.
        long slot = cancelled(clinic, "2027-01-14T15:00:00Z", Duration.ofHours(30), "CLAIMED");
        offer(clinic, slot, "CLAIMED");
        audit(clinic, slot, "SLOT_CANCELLED", NOW.toString());
        audit(clinic, slot, "SLOT_CANCELLED", NOW.plus(Duration.ofHours(2)).toString());

        for (String window : java.util.List.of("7d", "30d")) {
            mockMvc.perform(get("/api/admin/stats").param("window", window).header("X-Admin-Token", ADMIN_TOKEN))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.fillByCancellation.totalCancelled").value(1))
                    .andExpect(jsonPath("$.fillByCancellation.filled").value(1))
                    .andExpect(jsonPath("$.fillByCancellation.eligibleCancelled").value(1))
                    .andExpect(jsonPath("$.fillByCancellation.byHour[10].cancelled").value(1))
                    .andExpect(jsonPath("$.fillByCancellation.byLeadTime[3].cancelled").value(1))
                    .andExpect(jsonPath("$.fillByCancellation.byLeadTime[3].eligibleCancelled").value(1));
        }
    }

    private org.springframework.test.web.servlet.ResultActions stats() throws Exception {
        return mockMvc.perform(get("/api/admin/stats").header("X-Admin-Token", ADMIN_TOKEN))
                .andExpect(status().isOk());
    }

    private void offer(Session clinic, long slotId, String offerStatus) {
        String token = java.util.UUID.randomUUID().toString().replace("-", "")
                + java.util.UUID.randomUUID().toString().replace("-", "");
        jdbc.update("""
                INSERT INTO waitlist_entries (clinic_id, service_id, patient_name, unsubscribe_token)
                VALUES (?, ?, 'Patient Fictif', ?)""", clinic.clinicId(), clinic.serviceId(), token);
        Long entry = jdbc.queryForObject("SELECT id FROM waitlist_entries WHERE unsubscribe_token = ?", Long.class, token);
        jdbc.update("""
                INSERT INTO slot_offers (slot_id, waitlist_entry_id, token, status, expires_at, sent_at)
                VALUES (?, ?, ?, ?, '2027-01-14 18:30:00', '2027-01-14 15:00:00')""",
                slotId, entry, token, offerStatus);
    }

    private long cancelled(Session clinic, String cancelledAt, Duration lead, String slotStatus) {
        Instant cancelled = Instant.parse(cancelledAt);
        Instant starts = cancelled.plus(lead);
        jdbc.update("""
                INSERT INTO slots (clinic_id, service_id, practitioner_name, starts_at, ends_at, status)
                VALUES (?, ?, 'Dre Test', ?, ?, ?)""",
                clinic.clinicId(), clinic.serviceId(), sql(starts), sql(starts.plus(Duration.ofMinutes(30))), slotStatus);
        Long slotId = jdbc.queryForObject("SELECT MAX(id) FROM slots WHERE clinic_id = ?", Long.class, clinic.clinicId());
        jdbc.update("""
                INSERT INTO audit_logs (clinic_id, action, entity_type, entity_id, created_at)
                VALUES (?, 'SLOT_CANCELLED', 'SLOT', ?, ?)""",
                clinic.clinicId(), slotId, sql(cancelled));
        return slotId;
    }

    private static String sql(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC).format(SQL);
    }
}
