package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;

/** POST /api/clinics/{clinicId}/waitlist/{entryId}/cancel. */
class WaitlistCancelApiTest extends ApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    private Session clinic;

    @BeforeEach
    void registerClinic() throws Exception {
        clinic = register("Clinique Laurier", "admin@laurier.ca");
    }

    @Test
    void cancelsAWaitingEntry() throws Exception {
        long id = createdId(postAs(clinic.token(), clinic.path("/waitlist"),
                entryBody(clinic.serviceId(), "Marie")));

        cancel(clinic, id).andExpect(status().isOk()).andExpect(content().json("""
                {"id": %d, "clinicId": %d, "serviceId": %d, "patientName": "Marie", "patientEmail": "p@example.com",
                 "patientPhone": null, "notifyChannel": "EMAIL", "status": "CANCELLED",
                 "consentGivenAt": "2027-01-15T12:00:00Z", "smsStatus": "NOT_PROVIDED",
                 "emailStatus": "OK", "createdAt": "2027-01-15T12:00:00Z"}
                """.formatted(id, clinic.clinicId(), clinic.serviceId()), JsonCompareMode.STRICT));

        assertThat(entryStatus(id)).isEqualTo("CANCELLED");
    }

    @Test
    void cancellingANotifiedEntryExpiresOnlyItsOwnPendingOffers() throws Exception {
        Slot slot = data.slotOf(clinic.clinicId(), clinic.serviceId(), SlotStatus.OPEN);
        SlotOffer first = data.pendingOffer(slot, "Marie");
        data.setEntryStatus(first, WaitlistStatus.NOTIFIED);
        SlotOffer second = data.offer(data.anotherSlot(slot, SlotStatus.OPEN), first.getWaitlistEntry(),
                OfferStatus.PENDING, NOW.plusSeconds(60));
        SlotOffer superseded = data.offer(data.anotherSlot(slot, SlotStatus.CLAIMED), first.getWaitlistEntry(),
                OfferStatus.SUPERSEDED, NOW.plusSeconds(60));
        SlotOffer paul = data.pendingOffer(slot, "Paul");

        cancel(clinic, first.getWaitlistEntry().getId()).andExpect(status().isOk());

        assertThat(entryStatus(first.getWaitlistEntry().getId())).isEqualTo("CANCELLED");
        assertThat(offerStatus(first)).isEqualTo("EXPIRED");
        assertThat(offerStatus(second)).isEqualTo("EXPIRED");
        assertThat(offerStatus(superseded)).isEqualTo("SUPERSEDED");
        assertThat(offerStatus(paul)).isEqualTo("PENDING");
        postAs(null, "/api/public/offers/" + first.getToken() + "/claim", null)
                .andExpect(error(410, "OFFER_EXPIRED"));
        postAs(null, "/api/public/offers/" + paul.getToken() + "/claim", null).andExpect(status().isOk());
    }

    @ParameterizedTest
    @EnumSource(value = WaitlistStatus.class, names = {"CLAIMED", "CANCELLED"})
    void refusesAClosedEntry(WaitlistStatus closed) throws Exception {
        Slot slot = data.slotOf(clinic.clinicId(), clinic.serviceId(), SlotStatus.OPEN);
        SlotOffer offer = data.pendingOffer(slot, "Marie");
        data.setEntryStatus(offer, closed);

        cancel(clinic, offer.getWaitlistEntry().getId()).andExpect(error(409, "WAITLIST_ENTRY_INELIGIBLE"));

        assertThat(entryStatus(offer.getWaitlistEntry().getId())).isEqualTo(closed.name());
        assertThat(offerStatus(offer)).isEqualTo("PENDING");
    }

    @Test
    void refusesOtherClinicsAndUnknownEntries() throws Exception {
        Session other = register("Clinique Verdun", "admin@verdun.ca");
        long id = createdId(postAs(other.token(), other.path("/waitlist"), entryBody(other.serviceId(), "Marie")));

        cancel(clinic, id).andExpect(error(404, "NOT_FOUND"));
        cancel(clinic, 999_999).andExpect(error(404, "NOT_FOUND"));
        postAs(clinic.token(), other.path("/waitlist/" + id + "/cancel"), null).andExpect(error(403, "FORBIDDEN"));
        postAs(null, other.path("/waitlist/" + id + "/cancel"), null).andExpect(error(401, "UNAUTHORIZED"));

        assertThat(entryStatus(id)).isEqualTo("WAITING");
    }

    private ResultActions cancel(Session session, long entryId) throws Exception {
        return postAs(session.token(), session.path("/waitlist/" + entryId + "/cancel"), null);
    }

    private String entryStatus(long id) {
        return jdbc.queryForObject("SELECT status FROM waitlist_entries WHERE id = ?", String.class, id);
    }

    private String offerStatus(SlotOffer offer) {
        return jdbc.queryForObject("SELECT status FROM slot_offers WHERE id = ?", String.class, offer.getId());
    }
}
