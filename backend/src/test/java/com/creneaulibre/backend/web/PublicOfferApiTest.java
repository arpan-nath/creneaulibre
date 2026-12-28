package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistStatus;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;

class PublicOfferApiTest extends ApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void showsAPendingOffer() throws Exception {
        SlotOffer offer = data.pendingOffer(data.slot(SlotStatus.OPEN), "Marie");

        show(offer.getToken())
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"token": "%s", "status": "PENDING", "expiresAt": "2027-01-15T12:15:00Z",
                         "clinicName": "Clinique Rosemont", "serviceName": "Nettoyage dentaire",
                         "practitionerName": "Dr. Tremblay",
                         "startsAt": "2027-01-15T14:30:00Z", "endsAt": "2027-01-15T15:00:00Z",
                         "clinicAddress": null, "clinicPhone": null}
                        """.formatted(offer.getToken()), JsonCompareMode.STRICT));
    }

    @Test
    void showsHowToReachTheClinicBeforeAndAfterTheClaim() throws Exception {
        SlotOffer offer = data.pendingOffer(data.slot(SlotStatus.OPEN), "Marie");
        jdbc.update("UPDATE clinics SET address = '12, rue Masson', phone = '514-555-0123'");

        for (ResultActions result : new ResultActions[] {
                show(offer.getToken()), claim(offer.getToken()), show(offer.getToken())}) {
            result.andExpect(status().isOk())
                    .andExpect(jsonPath("$.clinicAddress").value("12, rue Masson"))
                    .andExpect(jsonPath("$.clinicPhone").value("514-555-0123"));
        }
    }

    /** Toujours 200 ; une offre PENDING échue ou devancée est présentée telle qu'une réclamation la trouverait. */
    @ParameterizedTest
    @CsvSource({
            "OPEN,    CLAIMED,    -60, CLAIMED",
            "OPEN,    SUPERSEDED, -60, SUPERSEDED",
            "OPEN,    EXPIRED,     60, EXPIRED",
            "CLAIMED, EXPIRED,    -60, EXPIRED",
            "OPEN,    PENDING,      1, PENDING",
            "OPEN,    PENDING,      0, EXPIRED",
            "CLAIMED, PENDING,    -60, SUPERSEDED"})
    void showsTheActualStatus(SlotStatus slotStatus, OfferStatus stored, long expiresIn, OfferStatus shown)
            throws Exception {
        SlotOffer offer = data.offer(data.slot(slotStatus), "Marie", stored, NOW.plusSeconds(expiresIn));

        show(offer.getToken()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value(shown.name()));
    }

    @Test
    void anOfferForAStartedSlotIsShownAsExpired() throws Exception {
        SlotOffer offer = data.pendingOffer(data.slot(SlotStatus.OPEN, NOW), "Marie");

        show(offer.getToken()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("EXPIRED"));
    }

    @Test
    void anUnknownTokenIsNotFound() throws Exception {
        show(TestData.newToken())
                .andExpect(error(404, "OFFER_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Offre introuvable."));
        claim(TestData.newToken())
                .andExpect(error(404, "OFFER_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Offre introuvable."));
    }

    @Test
    void theFirstClaimWinsAndTheOthersAreTold() throws Exception {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer winner = data.pendingOffer(slot, "Marie");
        SlotOffer loser = data.pendingOffer(slot, "Paul");

        claim(winner.getToken())
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"status": "CLAIMED", "slotId": %d, "startsAt": "2027-01-15T14:30:00Z",
                         "clinicName": "Clinique Rosemont", "clinicAddress": null, "clinicPhone": null}
                        """.formatted(slot.getId()), JsonCompareMode.STRICT));

        for (SlotOffer offer : new SlotOffer[] {winner, loser}) {
            claim(offer.getToken())
                    .andExpect(error(409, "SLOT_ALREADY_CLAIMED"))
                    .andExpect(jsonPath("$.message").value("Ce créneau vient tout juste d'être pris."));
        }
        show(winner.getToken()).andExpect(jsonPath("$.status").value("CLAIMED"));
        show(loser.getToken()).andExpect(jsonPath("$.status").value("SUPERSEDED"));
    }

    @ParameterizedTest
    @CsvSource({
            "OPEN,    SUPERSEDED, -60, WAITING,   409, SLOT_ALREADY_CLAIMED",
            "OPEN,    CLAIMED,    -60, CLAIMED,   409, SLOT_ALREADY_CLAIMED",
            "CLAIMED, PENDING,    -60, NOTIFIED,  409, SLOT_ALREADY_CLAIMED",
            "OPEN,    PENDING,    -60, CANCELLED, 410, OFFER_EXPIRED",
            "OPEN,    EXPIRED,     60, NOTIFIED,  410, OFFER_EXPIRED",
            "OPEN,    PENDING,     60, CANCELLED, 409, WAITLIST_ENTRY_INELIGIBLE",
            "OPEN,    PENDING,     60, CLAIMED,   409, WAITLIST_ENTRY_INELIGIBLE",
            "BOOKED,  PENDING,     60, NOTIFIED,  409, SLOT_ALREADY_CLAIMED",
            "EXPIRED, PENDING,     60, NOTIFIED,  409, SLOT_ALREADY_CLAIMED"})
    void claimRefusalsFollowTheContractPriority(SlotStatus slotStatus, OfferStatus offerStatus, long expiresIn,
            WaitlistStatus entryStatus, int httpStatus, String code) throws Exception {
        SlotOffer offer = data.offer(data.slot(slotStatus), "Marie", offerStatus, NOW.plusSeconds(expiresIn));
        data.setEntryStatus(offer, entryStatus);

        claim(offer.getToken()).andExpect(error(httpStatus, code));
    }

    @Test
    void anExpiredClaimUsesTheContractMessage() throws Exception {
        SlotOffer offer = data.offer(data.slot(SlotStatus.OPEN), "Marie", OfferStatus.PENDING, NOW);

        claim(offer.getToken())
                .andExpect(error(410, "OFFER_EXPIRED"))
                .andExpect(jsonPath("$.message").value("Cette offre a expiré."));
    }

    /** Parcours complet, uniquement par l'API ; le token est lu en base faute d'envoi de courriel. */
    @Test
    void fromCancellationToClaim() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        Instant start = NOW.plusSeconds(3600);
        long slot = createdId(postAs(clinic.token(), clinic.path("/slots"),
                slotBody(clinic.serviceId(), start.toString(), start.plusSeconds(1800).toString())));
        createdId(postAs(clinic.token(), clinic.path("/waitlist"), entryBody(clinic.serviceId(), "Marie")));
        postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null)
                .andExpect(jsonPath("$.offersSent").value(1));
        String token = jdbc.queryForObject("SELECT token FROM slot_offers", String.class);

        claim(token).andExpect(status().isOk()).andExpect(jsonPath("$.slotId").value(slot));

        getAs(clinic.token(), clinic.path("/slots?status=CLAIMED")).andExpect(jsonPath("$[0].id").value(slot));
        getAs(clinic.token(), clinic.path("/waitlist")).andExpect(jsonPath("$[0].status").value("CLAIMED"));
        postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null)
                .andExpect(error(409, "SLOT_NOT_BOOKED"));
    }

    private ResultActions show(String token) throws Exception {
        return getAs(null, "/api/public/offers/" + token);
    }

    private ResultActions claim(String token) throws Exception {
        return postAs(null, "/api/public/offers/" + token + "/claim", null);
    }
}
