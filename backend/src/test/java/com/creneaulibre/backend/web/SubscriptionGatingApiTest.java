package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Cancelling a slot requires an active subscription or a running trial (contract v1.4, section 4). */
class SubscriptionGatingApiTest extends ApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    private Session clinic;
    private String cancelPath;

    @BeforeEach
    void bookedSlotWithAWaitingPatient() throws Exception {
        clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        createdId(postAs(clinic.token(), clinic.path("/waitlist"), entryBody(clinic.serviceId(), "Marie")));
        long slot = createdId(postAs(clinic.token(), clinic.path("/slots"),
                slotBody(clinic.serviceId(), "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));
        cancelPath = clinic.path("/slots/" + slot + "/cancel");
    }

    @Test
    void aNewClinicCanCancelDuringItsTrial() throws Exception {
        postAs(clinic.token(), cancelPath, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.offersSent").value(1));
    }

    /** The third column is the number of seconds left in the trial, or null for no end date. */
    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "ACTIVE,   SOLO,   null",
            "ACTIVE,   CLINIC, -1",
            "TRIALING, TRIAL,  1"})
    void allows(String status, String plan, Long trialSecondsLeft) throws Exception {
        setSubscription(status, plan, trialSecondsLeft);

        postAs(clinic.token(), cancelPath, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.offersSent").value(1));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "TRIALING, TRIAL,  0",
            "TRIALING, TRIAL,  -1",
            "TRIALING, TRIAL,  null",
            "PAST_DUE, SOLO,   null",
            "PAST_DUE, SOLO,   3600",
            "CANCELED, CLINIC, null",
            "CANCELED, CLINIC, 3600"})
    void refusesWithoutTouchingTheSlot(String status, String plan, Long trialSecondsLeft) throws Exception {
        setSubscription(status, plan, trialSecondsLeft);

        postAs(clinic.token(), cancelPath, null).andExpect(error(402, "SUBSCRIPTION_REQUIRED"));

        assertThat(jdbc.queryForObject("SELECT status FROM slots", String.class)).isEqualTo("BOOKED");
        assertThat(jdbc.queryForObject("SELECT status FROM waitlist_entries", String.class)).isEqualTo("WAITING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM slot_offers", Integer.class)).isZero();
        // Everything else stays available.
        getAs(clinic.token(), clinic.path("/slots")).andExpect(status().isOk());
        postAs(clinic.token(), clinic.path("/waitlist"), entryBody(clinic.serviceId(), "Paul"))
                .andExpect(status().isCreated());
    }

    private void setSubscription(String status, String plan, Long trialSecondsLeft) {
        jdbc.update("UPDATE clinics SET subscription_status = ?, subscription_plan = ?, trial_ends_at = ?",
                status, plan, trialSecondsLeft == null ? null
                        : LocalDateTime.ofInstant(NOW.plusSeconds(trialSecondsLeft), ZoneOffset.UTC));
    }
}
