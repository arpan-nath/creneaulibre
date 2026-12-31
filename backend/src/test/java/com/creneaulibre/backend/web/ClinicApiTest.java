package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;

/** Services, créneaux, liste d'attente et annulation. L'horloge est figée au 2027-01-15T12:00:00Z. */
class ClinicApiTest extends ApiTestSupport {

    private static final String START = "2027-01-15T14:30:00Z";
    private static final String END = "2027-01-15T15:00:00Z";

    @Autowired
    private JdbcTemplate jdbc;

    private Session clinic;

    @BeforeEach
    void registerClinic() throws Exception {
        clinic = register("Clinique Rosemont", "admin@rosemont.ca");
    }

    // Services

    @Test
    void createsAndListsServices() throws Exception {
        long id = createService(clinic, "Nettoyage dentaire");

        getAs(clinic.token(), clinic.path("/services"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        [{"id": %d, "clinicId": %d, "name": "Consultation générale", "durationMinutes": 30,
                          "priceCents": null},
                         {"id": %d, "clinicId": %d, "name": "Nettoyage dentaire", "durationMinutes": 45,
                          "priceCents": null}]
                        """.formatted(clinic.serviceId(), clinic.clinicId(), id, clinic.clinicId()),
                        JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"durationMinutes\": 30}",
            "{\"name\": \"  \", \"durationMinutes\": 30}",
            "{\"name\": \"Suivi\"}",
            "{\"name\": \"Suivi\", \"durationMinutes\": 0}",
            "{\"name\": \"Suivi\", \"durationMinutes\": 1441}",
            "{\"name\": \"Suivi\", \"durationMinutes\": 30, \"priceCents\": -1}",
            "{\"name\": \"Suivi\", \"durationMinutes\": 30, \"priceCents\": 10000001}"})
    void rejectsAnInvalidService(String body) throws Exception {
        postAs(clinic.token(), clinic.path("/services"), body).andExpect(error(400, "VALIDATION_ERROR"));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 12_500, 10_000_000})
    void storesThePriceOfAService(int priceCents) throws Exception {
        postAs(clinic.token(), clinic.path("/services"),
                "{\"name\": \"Suivi\", \"durationMinutes\": 30, \"priceCents\": " + priceCents + "}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.priceCents").value(priceCents));

        getAs(clinic.token(), clinic.path("/services")).andExpect(jsonPath("$[1].priceCents").value(priceCents));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"name\": \"Suivi\", \"durationMinutes\": 30}",
            "{\"name\": \"Suivi\", \"durationMinutes\": 30, \"priceCents\": null}"})
    void thePriceIsOptional(String body) throws Exception {
        String created = read(postAs(clinic.token(), clinic.path("/services"), body)
                .andExpect(status().isCreated())).toString();

        assertThat(created).contains("\"priceCents\":null");
    }

    @Test
    void rejectsAFractionalDuration() throws Exception {
        postAs(clinic.token(), clinic.path("/services"), "{\"name\": \"Suivi\", \"durationMinutes\": 30.7}")
                .andExpect(error(400, "MALFORMED_REQUEST"));
    }

    // Créneaux

    @Test
    void createsABookedSlotWithUtcDates() throws Exception {
        String body = slotBody(clinic.serviceId(), "2027-01-15T09:30:00.789-05:00", END);

        long id = createdId(postAs(clinic.token(), clinic.path("/slots"), body));

        getAs(clinic.token(), clinic.path("/slots"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        [{"id": %d, "clinicId": %d, "serviceId": %d, "practitionerName": "Dr. Tremblay",
                          "startsAt": "2027-01-15T14:30:00Z", "endsAt": "2027-01-15T15:00:00Z", "status": "BOOKED"}]
                        """.formatted(id, clinic.clinicId(), clinic.serviceId()), JsonCompareMode.STRICT));
        assertThat(jdbc.queryForObject("SELECT CAST(starts_at AS CHAR(19)) FROM slots", String.class))
                .isEqualTo("2027-01-15 14:30:00");
    }

    @Test
    void filtersSlotsByStatus() throws Exception {
        long later = createSlot(clinic, clinic.serviceId(), "2027-01-16T14:30:00Z", "2027-01-16T15:00:00Z");
        long sooner = createSlot(clinic, clinic.serviceId(), START, END);
        cancel(clinic, later).andExpect(status().isOk());

        getAs(clinic.token(), clinic.path("/slots"))
                .andExpect(jsonPath("$[*].id", contains((int) sooner, (int) later)));
        getAs(clinic.token(), clinic.path("/slots?status=OPEN"))
                .andExpect(jsonPath("$[*].id", contains((int) later)));
        getAs(clinic.token(), clinic.path("/slots?status=CLAIMED")).andExpect(jsonPath("$", hasSize(0)));
        getAs(clinic.token(), clinic.path("/slots?status=INCONNU"))
                .andExpect(error(400, "INVALID_PARAMETER"))
                .andExpect(jsonPath("$.message", containsString("status")));
    }

    @Test
    void rejectsAnInvalidSlot() throws Exception {
        String path = clinic.path("/slots");
        long serviceId = clinic.serviceId();

        postAs(clinic.token(), path, "{}").andExpect(error(400, "VALIDATION_ERROR"));
        postAs(clinic.token(), path, slotBody(serviceId, START, START)).andExpect(error(400, "VALIDATION_ERROR"));
        postAs(clinic.token(), path, slotBody(serviceId, END, START)).andExpect(error(400, "VALIDATION_ERROR"));
        postAs(clinic.token(), path, slotBody(serviceId, START, "+12027-01-15T15:00:00Z"))
                .andExpect(error(400, "VALIDATION_ERROR"));
        postAs(clinic.token(), path, slotBody(serviceId, "demain", END)).andExpect(error(400, "MALFORMED_REQUEST"));
    }

    @Test
    void rejectsTheServiceOfAnotherClinic() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        postAs(clinic.token(), clinic.path("/slots"), slotBody(other.serviceId(), START, END))
                .andExpect(error(404, "SERVICE_NOT_FOUND"));
        postAs(clinic.token(), clinic.path("/waitlist"), entryBody(other.serviceId(), "Marie"))
                .andExpect(error(404, "SERVICE_NOT_FOUND"));
    }

    // Liste d'attente

    @Test
    void createsAndListsWaitlistEntries() throws Exception {
        JsonNode full = read(postAs(clinic.token(), clinic.path("/waitlist"), """
                {"serviceId": %d, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com",
                 "patientPhone": "+15145550199", "notifyChannel": "BOTH",
                 "smsConsentAttested": true, "emailConsentAttested": true}
                """.formatted(clinic.serviceId())).andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(12))
                .andExpect(jsonPath("$.clinicId").value(clinic.clinicId()))
                .andExpect(jsonPath("$.serviceId").value(clinic.serviceId()))
                .andExpect(jsonPath("$.patientName").value("Marie Gagnon"))
                .andExpect(jsonPath("$.patientEmail").value("marie@example.com"))
                .andExpect(jsonPath("$.patientPhone").value("+15145550199"))
                .andExpect(jsonPath("$.notifyChannel").value("BOTH"))
                .andExpect(jsonPath("$.status").value("WAITING"))
                .andExpect(jsonPath("$.consentGivenAt").value("2027-01-15T12:00:00Z"))
                .andExpect(jsonPath("$.smsStatus").value("OK"))
                .andExpect(jsonPath("$.emailStatus").value("OK"))
                .andExpect(jsonPath("$.createdAt").value("2027-01-15T12:00:00Z")));
        // Les champs optionnels absents ou vides sont présents dans la réponse, à null.
        JsonNode minimal = read(postAs(clinic.token(), clinic.path("/waitlist"), """
                {"serviceId": %d, "patientName": "Paul Roy", "patientEmail": "", "patientPhone": "+15145550100",
                 "notifyChannel": "SMS", "smsConsentAttested": true}
                """.formatted(clinic.serviceId())).andExpect(status().isCreated()));
        assertThat(minimal.size()).isEqualTo(12);
        assertThat(minimal.get("patientEmail").isNull()).isTrue();

        JsonNode list = read(getAs(clinic.token(), clinic.path("/waitlist")).andExpect(status().isOk()));
        assertThat(list).containsExactly(full, minimal);
    }

    @Test
    void rejectsAnInvalidWaitlistEntry() throws Exception {
        String path = clinic.path("/waitlist");
        String template = """
                {"serviceId": %d, "patientName": "Marie", "patientEmail": "%s", "notifyChannel": %s}
                """;

        postAs(clinic.token(), path, "{}").andExpect(error(400, "VALIDATION_ERROR"));
        postAs(clinic.token(), path, template.formatted(clinic.serviceId(), "invalide", "\"EMAIL\""))
                .andExpect(error(400, "INVALID_CONTACT"));
        postAs(clinic.token(), path, template.formatted(clinic.serviceId(), "a@b.ca", "\"PIGEON\""))
                .andExpect(error(400, "MALFORMED_REQUEST"));
        postAs(clinic.token(), path, template.formatted(clinic.serviceId(), "a@b.ca", "0"))
                .andExpect(error(400, "MALFORMED_REQUEST"));
    }

    @ParameterizedTest
    @CsvSource({
            "EMAIL, p@example.com, ,             201",
            "EMAIL, ,              +15145550199, 400",
            "EMAIL, '  ',          +15145550199, 400",
            "SMS,   ,              +15145550199, 201",
            "SMS,   p@example.com, ,             400",
            "SMS,   p@example.com, '  ',         400",
            "BOTH,  p@example.com, +15145550199, 201",
            "BOTH,  p@example.com, ,             400",
            "BOTH,  ,              +15145550199, 400",
            "BOTH,  ,              ,             400"})
    void theChosenChannelRequiresItsContactDetails(String channel, String email, String phone, int expected)
            throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("serviceId", clinic.serviceId());
        body.put("patientName", "Marie");
        body.put("patientEmail", email);
        body.put("patientPhone", phone);
        body.put("notifyChannel", channel);
        body.put("smsConsentAttested", true);
        body.put("emailConsentAttested", true);

        ResultActions result = postAs(clinic.token(), clinic.path("/waitlist"), json.writeValueAsString(body));

        result.andExpect(expected == 201 ? status().isCreated() : error(400, "VALIDATION_ERROR"));
    }

    @ParameterizedTest
    @CsvSource({
            "514 555-0199,     +15145550199",
            "(514) 555.0199,   +15145550199",
            "1-514-555-0199,   +15145550199",
            "+33 6 12 34 56 78, +33612345678"})
    void storesThePhoneAsE164(String phone, String stored) throws Exception {
        postAs(clinic.token(), clinic.path("/waitlist"), phoneBody(phone, "SMS"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.patientPhone").value(stored));

        assertThat(jdbc.queryForObject("SELECT patient_phone FROM waitlist_entries", String.class))
                .isEqualTo(stored);
    }

    /** Whatever the channel: an unused phone number must be valid too. */
    @ParameterizedTest
    @ValueSource(strings = {"abc", "555-0199", "+0123456789", "+1234567890123456", "( ) - .", "+15140550199",
            "514/555-0199"})
    void rejectsAnInvalidPhone(String phone) throws Exception {
        for (String channel : List.of("SMS", "EMAIL", "BOTH")) {
            postAs(clinic.token(), clinic.path("/waitlist"), phoneBody(phone, channel))
                    .andExpect(error(400, "INVALID_CONTACT"))
                    .andExpect(jsonPath("$.message", containsString("téléphone")));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries", Integer.class)).isZero();
    }

    private String phoneBody(String phone, String channel) {
        return """
                {"serviceId": %d, "patientName": "Marie", "patientEmail": "p@example.com", "patientPhone": "%s",
                 "notifyChannel": "%s", "smsConsentAttested": true, "emailConsentAttested": true}
                """.formatted(clinic.serviceId(), phone, channel);
    }

    // Annulation

    @Test
    void cancelOffersTheSlotToWaitingPatientsOfTheSameClinicAndService() throws Exception {
        Session otherClinic = register("Clinique Laurier", "admin@laurier.ca");
        long otherService = createService(clinic, "Nettoyage dentaire");
        long marie = createEntry(clinic, clinic.serviceId(), "Marie");
        long paul = createEntry(clinic, clinic.serviceId(), "Paul");
        long cancelled = createEntry(clinic, clinic.serviceId(), "Luc");
        long notified = createEntry(clinic, clinic.serviceId(), "Anne");
        long claimed = createEntry(clinic, clinic.serviceId(), "Zoé");
        setEntryStatus(cancelled, "CANCELLED");
        setEntryStatus(notified, "NOTIFIED");
        setEntryStatus(claimed, "CLAIMED");
        long wrongService = createEntry(clinic, otherService, "Jean");
        long wrongClinic = createEntry(otherClinic, otherClinic.serviceId(), "Lise");
        long slot = createSlot(clinic, clinic.serviceId(), START, END);

        cancel(clinic, slot)
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"slot": {"id": %d, "clinicId": %d, "serviceId": %d, "practitionerName": "Dr. Tremblay",
                                  "startsAt": "%s", "endsAt": "%s", "status": "OPEN"},
                         "offersSent": 2}
                        """.formatted(slot, clinic.clinicId(), clinic.serviceId(), START, END),
                        JsonCompareMode.STRICT));

        List<Map<String, Object>> offers = jdbc.queryForList("""
                SELECT slot_id, waitlist_entry_id, token, status, CAST(expires_at AS CHAR(19)) AS expires_at
                FROM slot_offers ORDER BY id
                """);
        assertThat(offers).extracting(offer -> offer.get("waitlist_entry_id")).containsExactly(marie, paul);
        assertThat(offers).allSatisfy(offer -> {
            assertThat(offer).containsEntry("slot_id", slot).containsEntry("status", "PENDING")
                    .containsEntry("expires_at", "2027-01-15 12:30:00");
            assertThat((String) offer.get("token")).matches("[0-9a-f]{64}");
        });
        assertThat(offers).extracting(offer -> offer.get("token")).doesNotHaveDuplicates();
        assertThat(entryStatus(marie)).isEqualTo("NOTIFIED");
        assertThat(entryStatus(paul)).isEqualTo("NOTIFIED");
        assertThat(entryStatus(cancelled)).isEqualTo("CANCELLED");
        assertThat(entryStatus(notified)).isEqualTo("NOTIFIED");
        assertThat(entryStatus(claimed)).isEqualTo("CLAIMED");
        assertThat(entryStatus(wrongService)).isEqualTo("WAITING");
        assertThat(entryStatus(wrongClinic)).isEqualTo("WAITING");
    }

    @Test
    void cancelRefusesASlotThatIsNotBooked() throws Exception {
        createEntry(clinic, clinic.serviceId(), "Marie");
        long slot = createSlot(clinic, clinic.serviceId(), START, END);
        cancel(clinic, slot).andExpect(status().isOk());

        cancel(clinic, slot).andExpect(error(409, "SLOT_NOT_BOOKED"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM slot_offers", Integer.class)).isEqualTo(1);
    }

    @Test
    void cancelDoesNotRevealTheSlotsOfAnotherClinic() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        long otherSlot = createSlot(other, other.serviceId(), START, END);

        cancel(clinic, otherSlot).andExpect(error(404, "NOT_FOUND"));
        cancel(clinic, 999_999).andExpect(error(404, "NOT_FOUND"));
        postAs(clinic.token(), clinic.path("/slots/abc/cancel"), null).andExpect(error(400, "INVALID_PARAMETER"));

        getAs(other.token(), other.path("/slots")).andExpect(jsonPath("$[0].status").value("BOOKED"));
    }

    @Test
    void cancellingASlotThatHasStartedNotifiesNobody() throws Exception {
        long marie = createEntry(clinic, clinic.serviceId(), "Marie");
        long slot = createSlot(clinic, clinic.serviceId(), "2027-01-15T12:00:00Z", "2027-01-15T12:30:00Z");

        cancel(clinic, slot)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slot.status").value("OPEN"))
                .andExpect(jsonPath("$.offersSent").value(0));

        assertThat(entryStatus(marie)).isEqualTo("WAITING");
    }

    private long createService(Session session, String name) throws Exception {
        return createdId(postAs(session.token(), session.path("/services"),
                "{\"name\": \"" + name + "\", \"durationMinutes\": 45}"));
    }

    private long createSlot(Session session, long serviceId, String startsAt, String endsAt) throws Exception {
        return createdId(postAs(session.token(), session.path("/slots"), slotBody(serviceId, startsAt, endsAt)));
    }

    private long createEntry(Session session, long serviceId, String name) throws Exception {
        return createdId(postAs(session.token(), session.path("/waitlist"), entryBody(serviceId, name)));
    }

    private ResultActions cancel(Session session, long slotId) throws Exception {
        return postAs(session.token(), session.path("/slots/" + slotId + "/cancel"), null);
    }

    private void setEntryStatus(long id, String status) {
        jdbc.update("UPDATE waitlist_entries SET status = ? WHERE id = ?", status, id);
    }

    private String entryStatus(long id) {
        return jdbc.queryForObject("SELECT status FROM waitlist_entries WHERE id = ?", String.class, id);
    }
}
