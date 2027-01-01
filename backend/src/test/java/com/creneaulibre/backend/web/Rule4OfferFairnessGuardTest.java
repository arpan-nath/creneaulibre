package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.notification.DeliveryResult;
import com.creneaulibre.backend.notification.NotificationSender;
import com.creneaulibre.backend.notification.OfferNotification;
import com.creneaulibre.backend.service.OfferExpirationService;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;

/**
 * Guard of design principle 4, over the real path from the cancellation to the claim: everyone is notified together,
 * and nothing is offered once the slot is claimed. The refusal of a late claim is covered by PublicOfferApiTest.
 */
class Rule4OfferFairnessGuardTest extends ApiTestSupport {

    private static final List<OfferNotification> SENT = new CopyOnWriteArrayList<>();

    @TestBean
    private NotificationSender sender;

    /** Synchronous, so that the absence of a send can be checked without waiting. */
    @TestBean(name = "notificationExecutor")
    private TaskExecutor executor;

    static NotificationSender sender() {
        return notification -> {
            SENT.add(notification);
            return DeliveryResult.sent();
        };
    }

    static TaskExecutor executor() {
        return new SyncTaskExecutor();
    }

    @Autowired
    private OfferExpirationService expiration;

    @Autowired
    private JdbcTemplate jdbc;

    private Session clinic;
    private long slot;

    @BeforeEach
    void bookedSlot() throws Exception {
        clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        slot = createdId(postAs(clinic.token(), clinic.path("/slots"),
                slotBody(clinic.serviceId(), "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));
        SENT.clear();
    }

    /** More patients than app.offers.wave-size, which must only limit the waves that follow. */
    @Test
    void aCancellationNotifiesAllTheEligiblePatientsTogether() throws Exception {
        List<String> patients = IntStream.rangeClosed(1, 2 * expiration.getWaveSize() + 1)
                .mapToObj(i -> "Patient " + i).toList();
        for (String patient : patients) {
            addPatient(patient);
        }

        cancelSlot(patients.size());

        assertThat(SENT).extracting(OfferNotification::patientName).containsExactlyElementsOf(patients);
        // Same deadline for everyone.
        assertThat(SENT).extracting(OfferNotification::expiresAt).containsOnly(NOW.plusSeconds(30 * 60));
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT sent_at) FROM slot_offers", Integer.class)).isEqualTo(1);
    }

    @Test
    void nothingIsOfferedOnceTheSlotIsClaimed() throws Exception {
        addPatient("Marie");
        addPatient("Paul");
        cancelSlot(2);
        postAs(null, "/api/public/offers/" + tokenOf("Marie") + "/claim", null).andExpect(status().isOk());
        SENT.clear();
        // Paul is waiting again, and Luc was never offered this slot.
        addPatient("Luc");
        jdbc.update("UPDATE slot_offers SET expires_at = '2027-01-15 12:00:00'");

        expiration.expireDue();
        expiration.expireDue();
        postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null)
                .andExpect(error(409, "SLOT_NOT_BOOKED"));

        assertThat(SENT).isEmpty();
        assertThat(jdbc.queryForList("SELECT status FROM slot_offers ORDER BY id", String.class))
                .containsExactly("CLAIMED", "SUPERSEDED");
        // Still told that the slot is taken, even once the offer is past its deadline.
        postAs(null, "/api/public/offers/" + tokenOf("Paul") + "/claim", null)
                .andExpect(error(409, "SLOT_ALREADY_CLAIMED"));
    }

    private void addPatient(String name) throws Exception {
        createdId(postAs(clinic.token(), clinic.path("/waitlist"), entryBody(clinic.serviceId(), name)));
    }

    private void cancelSlot(int offers) throws Exception {
        postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.offersSent").value(offers));
    }

    private String tokenOf(String patientName) {
        return jdbc.queryForObject("""
                SELECT o.token FROM slot_offers o JOIN waitlist_entries e ON e.id = o.waitlist_entry_id
                WHERE e.patient_name = ?
                """, String.class, patientName);
    }
}
