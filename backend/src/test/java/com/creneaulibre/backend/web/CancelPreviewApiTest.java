package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.domain.WaitlistStatus;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;

/** GET /api/clinics/{clinicId}/slots/{slotId}/cancel-preview, compared with what the cancellation really does. */
class CancelPreviewApiTest extends ApiTestSupport {

    @Autowired
    private WaitlistEntryRepository entries;

    @Autowired
    private JdbcTemplate jdbc;

    private Session owner;
    private Slot slot;

    @BeforeEach
    void bookedSlot() throws Exception {
        owner = register("Clinique Rosemont", "admin@rosemont.ca");
        slot = data.slotOf(owner.clinicId(), owner.serviceId(), SlotStatus.BOOKED);
    }

    @Test
    void describesTheRecipientsToTheOwnerAndTheStaff() throws Exception {
        long marie = waiting("Marie Tremblay", 20, NotifyChannel.SMS);
        long paul = waiting("Paul Roy", 10, NotifyChannel.BOTH);
        String expected = """
                {"slotId": %d, "serviceId": %d, "serviceName": "Consultation générale", "waveSize": 3,
                 "totalEligible": 2, "recipients": [
                   {"waitlistEntryId": %d, "patientName": "Marie Tremblay", "channel": "SMS"},
                   {"waitlistEntryId": %d, "patientName": "Paul Roy", "channel": "BOTH"}]}
                """.formatted(slot.getId(), owner.serviceId(), marie, paul);

        for (Session session : List.of(owner, addStaff(owner, "reception@rosemont.ca"))) {
            String body = getAs(session.token(), path(slot)).andExpect(status().isOk())
                    .andExpect(content().json(expected, JsonCompareMode.STRICT))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(body).doesNotContain("@", "555", "token", "Email", "Phone");
        }
    }

    /** More patients than the size of a wave, which does not limit a cancellation; created out of order. */
    @Test
    void announcesExactlyThePatientsThatTheCancellationNotifies() throws Exception {
        long third = waiting("C", 20, NotifyChannel.EMAIL);
        long fourth = waiting("D", 20, NotifyChannel.EMAIL);
        long fifth = waiting("E", 10, NotifyChannel.EMAIL);
        long first = waiting("A", 40, NotifyChannel.EMAIL);
        long second = waiting("B", 30, NotifyChannel.EMAIL);
        for (WaitlistStatus status : WaitlistStatus.values()) {
            if (status != WaitlistStatus.WAITING) {
                setStatus(waiting("Not waiting", 60, NotifyChannel.EMAIL), status);
            }
        }
        long otherService = createdId(postAs(owner.token(), owner.path("/services"),
                "{\"name\": \"Suivi\", \"durationMinutes\": 20}"));
        Slot otherSlot = data.slotOf(owner.clinicId(), otherService, SlotStatus.BOOKED);
        waiting(otherSlot, "Other service", 60, NotifyChannel.EMAIL);
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        waiting(data.slotOf(other.clinicId(), other.serviceId(), SlotStatus.BOOKED), "Other clinic", 60,
                NotifyChannel.EMAIL);

        JsonNode preview = preview(slot);

        assertThat(preview.get("waveSize").asInt()).isEqualTo(3);
        assertThat(preview.get("totalEligible").asInt()).isEqualTo(5);
        assertThat(recipientIds(preview)).containsExactly(first, second, third, fourth, fifth);
        assertCancelNotifies(recipientIds(preview));
    }

    @Test
    void hasNoSideEffect() throws Exception {
        waiting("Marie", 10, NotifyChannel.EMAIL);

        assertThat(preview(slot)).isEqualTo(preview(slot));

        assertThat(count("slot_offers")).isZero();
        assertThat(count("audit_logs")).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM slots", String.class)).isEqualTo("BOOKED");
        assertThat(jdbc.queryForObject("SELECT status FROM waitlist_entries", String.class)).isEqualTo("WAITING");
    }

    @ParameterizedTest
    @EnumSource(OfferStatus.class)
    void leavesOutThePatientsAlreadyOfferedThisSlot(OfferStatus status) throws Exception {
        SlotOffer known = data.offer(slot, "Already offered", status, NOW.plusSeconds(60));
        Slot elsewhere = data.anotherSlot(slot, SlotStatus.OPEN);
        SlotOffer other = data.offer(elsewhere, "Offered another slot", OfferStatus.EXPIRED, NOW);
        assertThat(entries.findById(known.getWaitlistEntry().getId()).orElseThrow().getStatus())
                .isEqualTo(WaitlistStatus.WAITING);

        JsonNode preview = preview(slot);

        assertThat(recipientIds(preview)).containsExactly(other.getWaitlistEntry().getId());
        jdbc.update("DELETE FROM slot_offers WHERE slot_id = ?", elsewhere.getId());
        postAs(owner.token(), owner.path("/slots/" + slot.getId() + "/cancel"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.offersSent").value(1));
        assertThat(jdbc.queryForList("""
                SELECT e.id, e.patient_name FROM slot_offers o JOIN waitlist_entries e ON e.id = o.waitlist_entry_id
                WHERE o.slot_id = ? AND o.id <> ?""", slot.getId(), known.getId()))
                .singleElement().satisfies(notified -> assertThat(notified)
                        .containsEntry("id", other.getWaitlistEntry().getId())
                        .containsEntry("patient_name", "Offered another slot"));
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -60})
    void nobodyIsEligibleOnceTheSlotHasStarted(long startsIn) throws Exception {
        waiting("Marie", 10, NotifyChannel.EMAIL);
        Slot started = data.anotherSlot(slot, SlotStatus.BOOKED, NOW.plusSeconds(startsIn));

        assertNobody(started);
        postAs(owner.token(), owner.path("/slots/" + started.getId() + "/cancel"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.offersSent").value(0));
    }

    @Test
    void anEmptyWaitlistGivesNoRecipient() throws Exception {
        assertNobody(slot);
        assertCancelNotifies(List.of());
    }

    @ParameterizedTest
    @EnumSource(SlotStatus.class)
    void isAvailableWhateverTheStatusAndTheSubscription(SlotStatus status) throws Exception {
        long marie = waiting("Marie", 10, NotifyChannel.EMAIL);
        jdbc.update("UPDATE clinics SET subscription_status = 'CANCELED'");

        assertThat(recipientIds(preview(data.anotherSlot(slot, status)))).containsExactly(marie);
    }

    @Test
    void refusesOtherClinicsAndUnknownSlots() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        getAs(other.token(), path(slot)).andExpect(error(403, "FORBIDDEN"));
        getAs(null, path(slot)).andExpect(error(401, "UNAUTHORIZED"));
        getAs(other.token(), other.path("/slots/" + slot.getId() + "/cancel-preview"))
                .andExpect(error(404, "NOT_FOUND"));
        getAs(owner.token(), owner.path("/slots/999999/cancel-preview")).andExpect(error(404, "NOT_FOUND"));
    }

    private long waiting(String patientName, long minutesAgo, NotifyChannel channel) {
        return waiting(slot, patientName, minutesAgo, channel);
    }

    private long waiting(Slot slot, String patientName, long minutesAgo, NotifyChannel channel) {
        return entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), patientName, "p@example.com",
                "+15145550199", channel, NOW.minus(Duration.ofMinutes(minutesAgo)))).getId();
    }

    private void setStatus(long entryId, WaitlistStatus status) {
        jdbc.update("UPDATE waitlist_entries SET status = ? WHERE id = ?", status.name(), entryId);
    }

    private String path(Slot slot) {
        return owner.path("/slots/" + slot.getId() + "/cancel-preview");
    }

    private JsonNode preview(Slot slot) throws Exception {
        return read(getAs(owner.token(), path(slot)).andExpect(status().isOk()));
    }

    private static List<Long> recipientIds(JsonNode preview) {
        List<Long> ids = new ArrayList<>();
        preview.get("recipients").forEach(recipient -> ids.add(recipient.get("waitlistEntryId").asLong()));
        return ids;
    }

    private void assertNobody(Slot slot) throws Exception {
        getAs(owner.token(), path(slot)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEligible").value(0))
                .andExpect(jsonPath("$.recipients").isArray())
                .andExpect(jsonPath("$.recipients").isEmpty());
    }

    /** The offers are created in the order in which the patients are served. */
    private void assertCancelNotifies(List<Long> entryIds) throws Exception {
        postAs(owner.token(), owner.path("/slots/" + slot.getId() + "/cancel"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.offersSent").value(entryIds.size()));
        assertThat(jdbc.queryForList(
                "SELECT waitlist_entry_id FROM slot_offers WHERE slot_id = ? ORDER BY id", Long.class, slot.getId()))
                .isEqualTo(entryIds);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
