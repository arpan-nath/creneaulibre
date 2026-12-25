package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.service.SlotClaimService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;

/** GET /api/clinics/{clinicId}/slots/{slotId}/offers. */
class SlotOffersApiTest extends ApiTestSupport {

    @Autowired
    private SlotClaimService claims;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void listsTheOffersOfTheSlotById() throws Exception {
        Session clinic = register("Clinique Laurier", "admin@laurier.ca");
        Slot slot = slotOf(clinic, SlotStatus.OPEN);
        SlotOffer marie = data.pendingOffer(slot, "Marie Gagnon");
        SlotOffer paul = data.pendingOffer(slot, "Paul Roy");
        data.pendingOffer(data.anotherSlot(slot, SlotStatus.OPEN), "Ailleurs");
        jdbc.update("UPDATE waitlist_entries SET notify_channel = 'BOTH' WHERE patient_name = 'Paul Roy'");
        claims.claim(paul.getToken());

        getAs(clinic.token(), clinic.path("/slots/" + slot.getId() + "/offers"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        [{"id": %d, "slotId": %d, "waitlistEntryId": %d, "patientName": "Marie Gagnon",
                          "notifyChannel": "EMAIL", "token": "%s", "claimUrl": "http://localhost:3000/claim/%s",
                          "status": "SUPERSEDED", "sentAt": "2027-01-15T11:59:00Z",
                          "expiresAt": "2027-01-15T12:15:00Z", "claimedAt": null},
                         {"id": %d, "slotId": %d, "waitlistEntryId": %d, "patientName": "Paul Roy",
                          "notifyChannel": "BOTH", "token": "%s", "claimUrl": "http://localhost:3000/claim/%s",
                          "status": "CLAIMED", "sentAt": "2027-01-15T11:59:00Z",
                          "expiresAt": "2027-01-15T12:15:00Z", "claimedAt": "2027-01-15T12:00:00Z"}]
                        """.formatted(
                                marie.getId(), slot.getId(), marie.getWaitlistEntry().getId(),
                                marie.getToken(), marie.getToken(),
                                paul.getId(), slot.getId(), paul.getWaitlistEntry().getId(),
                                paul.getToken(), paul.getToken()), JsonCompareMode.STRICT))
                .andExpect(jsonPath("$[*].id", contains(marie.getId().intValue(), paul.getId().intValue())));
    }

    /** Une offre PENDING échue est EXPIRED avant même le passage du job, comme sur la page publique. */
    @ParameterizedTest
    @CsvSource({
            "PENDING,    3600,   1, PENDING",
            "PENDING,    3600,   0, EXPIRED",
            "PENDING,       0, 600, EXPIRED",
            "EXPIRED,    3600, 600, EXPIRED",
            "SUPERSEDED, 3600, -60, SUPERSEDED"})
    void showsTheSameStatusAsThePublicPage(OfferStatus stored, long startsIn, long expiresIn, OfferStatus shown)
            throws Exception {
        Session clinic = register("Clinique Laurier", "admin@laurier.ca");
        Slot slot = data.anotherSlot(slotOf(clinic, SlotStatus.OPEN), SlotStatus.OPEN, NOW.plusSeconds(startsIn));
        SlotOffer offer = data.offer(slot, "Marie", stored, NOW.plusSeconds(expiresIn));

        getAs(clinic.token(), clinic.path("/slots/" + slot.getId() + "/offers"))
                .andExpect(jsonPath("$[0].status").value(shown.name()));
        getAs(null, "/api/public/offers/" + offer.getToken())
                .andExpect(jsonPath("$.status").value(shown.name()));
    }

    @Test
    void aSlotWithoutOffersGivesAnEmptyList() throws Exception {
        Session clinic = register("Clinique Laurier", "admin@laurier.ca");
        Slot slot = slotOf(clinic, SlotStatus.BOOKED);

        getAs(clinic.token(), clinic.path("/slots/" + slot.getId() + "/offers"))
                .andExpect(status().isOk()).andExpect(content().json("[]", JsonCompareMode.STRICT));
    }

    @Test
    void refusesOtherClinicsAndUnknownSlots() throws Exception {
        Session clinic = register("Clinique Laurier", "admin@laurier.ca");
        Session other = register("Clinique Verdun", "admin@verdun.ca");
        Slot otherSlot = slotOf(other, SlotStatus.OPEN);
        data.pendingOffer(otherSlot, "Marie");
        String offers = "/slots/" + otherSlot.getId() + "/offers";

        getAs(clinic.token(), other.path(offers)).andExpect(error(403, "FORBIDDEN"));
        getAs(null, other.path(offers)).andExpect(error(401, "UNAUTHORIZED"));
        getAs(clinic.token(), clinic.path(offers)).andExpect(error(404, "NOT_FOUND"));
        getAs(clinic.token(), clinic.path("/slots/999999/offers")).andExpect(error(404, "NOT_FOUND"));
    }

    private Slot slotOf(Session session, SlotStatus status) throws Exception {
        return data.slotOf(session.clinicId(), session.serviceId(), status);
    }
}
