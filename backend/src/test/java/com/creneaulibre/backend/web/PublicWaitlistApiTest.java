package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;

/** Inscription publique (contrat v1.3, section 8) : sauf mention contraire, aucun appel n'envoie de JWT. */
class PublicWaitlistApiTest extends ApiTestSupport {

    private static final String CLINIC = "/api/public/clinics/clinique-rosemont";
    private static final String JOIN = CLINIC + "/waitlist";
    private static final int THREADS = 8;

    @Autowired
    private JdbcTemplate jdbc;

    private Session clinic;

    @BeforeEach
    void registerClinic() throws Exception {
        clinic = register("Clinique Rosemont", "admin@rosemont.ca");
    }

    @Test
    void showsTheClinicAndItsServicesOrderedById() throws Exception {
        register("Clinique Laurier", "admin@laurier.ca");
        long second = addService(clinic, "Nettoyage dentaire", 45);
        long third = addService(clinic, "Blanchiment", 60);

        JsonNode body = read(getAs(null, CLINIC).andExpect(status().isOk()));

        assertThat(body).isEqualTo(json.readTree("""
                {"clinicName": "Clinique Rosemont", "clinicSlug": "clinique-rosemont",
                 "address": null, "phone": null, "services": [
                  {"id": %d, "name": "Consultation générale", "durationMinutes": 30},
                  {"id": %d, "name": "Nettoyage dentaire", "durationMinutes": 45},
                  {"id": %d, "name": "Blanchiment", "durationMinutes": 60}]}
                """.formatted(clinic.serviceId(), second, third)));
    }

    @Test
    void anUnknownSlugIsNotFound() throws Exception {
        getAs(null, "/api/public/clinics/inconnue").andExpect(error(404, "NOT_FOUND"));
        postAs(null, "/api/public/clinics/inconnue/waitlist", body().toString()).andExpect(error(404, "NOT_FOUND"));
    }

    @Test
    void joinsWithoutExposingAnyPersonalData() throws Exception {
        JsonNode created = read(join(body()).andExpect(status().isCreated()));

        ObjectNode expected = json.createObjectNode();
        expected.set("id", created.get("id"));
        expected.put("clinicName", "Clinique Rosemont").put("serviceName", "Consultation générale")
                .put("notifyChannel", "BOTH").put("status", "WAITING");
        assertThat(created).isEqualTo(expected);
        assertThat(created.get("id").isIntegralNumber()).isTrue();
    }

    @Test
    void theEntryIsVisibleToTheClinicAndReceivesOffers() throws Exception {
        long id = createdId(join(body().put("patientName", "  Marie Gagnon ")
                .put("patientEmail", " Marie@Example.COM ").put("patientPhone", " +1 (514) 555-0199 ")));

        getAs(clinic.token(), clinic.path("/waitlist"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].serviceId").value(clinic.serviceId()))
                .andExpect(jsonPath("$[0].patientName").value("Marie Gagnon"))
                .andExpect(jsonPath("$[0].patientEmail").value("marie@example.com"))
                .andExpect(jsonPath("$[0].patientPhone").value("+15145550199"))
                .andExpect(jsonPath("$[0].status").value("WAITING"));

        long slot = createdId(postAs(clinic.token(), clinic.path("/slots"),
                slotBody(clinic.serviceId(), "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));
        postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offersSent").value(1));
        join(body()).andExpect(error(409, "WAITLIST_ALREADY_JOINED"));
    }

    @Test
    void ignoresAStaleToken() throws Exception {
        getAs("perime", CLINIC).andExpect(status().isOk());
        postAs("perime", JOIN, body().toString()).andExpect(status().isCreated());
    }

    @Test
    void requiresAnExplicitConsent() throws Exception {
        for (ObjectNode refused : List.of(body().put("consent", false), body().putNull("consent"),
                body().without("consent"))) {
            join(refused).andExpect(error(400, "VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.message", containsString("consentement")));
        }
        assertThat(countEntries()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"serviceId", "patientName", "notifyChannel"})
    void requiresTheMandatoryFields(String field) throws Exception {
        join(body().without(field)).andExpect(error(400, "VALIDATION_ERROR"));
        join(body().putNull(field)).andExpect(error(400, "VALIDATION_ERROR"));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "EMAIL, null, +15145550199, courriel",
            "EMAIL, '  ', +15145550199, courriel",
            "SMS, marie@example.com, null, téléphone",
            "SMS, marie@example.com, '  ', téléphone",
            "BOTH, marie@example.com, null, téléphone",
            "BOTH, null, +15145550199, courriel"})
    void requiresTheContactsOfTheChannel(String channel, String email, String phone, String expected)
            throws Exception {
        join(body(email, phone, channel)).andExpect(error(400, "VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message", containsString(expected)));
    }

    /** Even for a contact that the chosen channel does not use. */
    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "EMAIL, pas-un-courriel, null, INVALID_CONTACT",
            "SMS, a@b, +15145550199, INVALID_CONTACT",
            "SMS, marie@example.com, ( ) - ., INVALID_CONTACT",
            "SMS, null, abc, INVALID_CONTACT",
            "SMS, null, 555-0199, INVALID_CONTACT",
            "SMS, null, 514/555-0199, INVALID_CONTACT",
            "SMS, null, +15140550199, INVALID_CONTACT",
            "SMS, null, +0123456789, INVALID_CONTACT",
            "SMS, null, +1234567890123456, INVALID_CONTACT",
            "EMAIL, marie@example.com, abc, INVALID_CONTACT",
            "SMS, null, 123456789012345678901234567890123, INVALID_CONTACT"})
    void refusesInvalidContacts(String channel, String email, String phone, String code) throws Exception {
        join(body(email, phone, channel)).andExpect(error(400, code));
        assertThat(countEntries()).isZero();
    }

    @Test
    void validatesTheLengths() throws Exception {
        join(body().put("patientName", "x".repeat(151))).andExpect(error(400, "VALIDATION_ERROR"));
        join(body().put("patientEmail", "x".repeat(250) + "@example.com")).andExpect(error(400, "INVALID_CONTACT"));
    }

    @Test
    void refusesAServiceOfAnotherClinic() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        join(body().put("serviceId", other.serviceId())).andExpect(error(404, "NOT_FOUND"));
        join(body().put("serviceId", 999999)).andExpect(error(404, "NOT_FOUND"));
        assertThat(countEntries()).isZero();
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "WAITING, ' MARIE@Example.com ', null, EMAIL",
            "NOTIFIED, ' MARIE@Example.com ', null, EMAIL",
            "WAITING, null, +1 (514) 555.01-99, SMS",
            "NOTIFIED, null, +1 (514) 555.01-99, SMS",
            "WAITING, null, +1\u00a0514\u202f555\u20110199, SMS",
            "WAITING, autre@example.com, +1-514-555-0199, BOTH",
            "WAITING, null, 514 555-0199, SMS",
            "NOTIFIED, null, 1 (514) 555-0199, SMS",
            "WAITING, marie@example.com, +14385550000, BOTH"})
    void refusesAnActiveDuplicate(String status, String email, String phone, String channel) throws Exception {
        join(body()).andExpect(status().isCreated());
        setStatus(status);

        join(body(email, phone, channel)).andExpect(error(409, "WAITLIST_ALREADY_JOINED"));
        assertThat(countEntries()).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"514 555-0199, +15145550199", "+15145550199, 514 555-0199"})
    void theSamePhoneIsADuplicateWithOrWithoutItsCountryCode(String first, String second) throws Exception {
        join(body(null, first, "SMS")).andExpect(status().isCreated());

        join(body(null, second, "SMS")).andExpect(error(409, "WAITLIST_ALREADY_JOINED"));
        assertThat(jdbc.queryForObject("SELECT patient_phone FROM waitlist_entries", String.class))
                .isEqualTo("+15145550199");
    }

    /** Rows written before phone numbers were normalized on the clinic endpoint. */
    @Test
    void comparesWithPhonesStoredBeforeNormalization() throws Exception {
        join(body(null, "+15145550199", "SMS")).andExpect(status().isCreated());
        jdbc.update("UPDATE waitlist_entries SET patient_phone = '514 555-0199'");

        join(body(null, "+15145550199", "SMS")).andExpect(error(409, "WAITLIST_ALREADY_JOINED"));
    }

    @Test
    void recordsWhenThePatientConsented() throws Exception {
        join(body()).andExpect(status().isCreated());

        assertThat(jdbc.queryForObject(
                "SELECT CAST(consent_given_at AS CHAR(19)) FROM waitlist_entries", String.class))
                .isEqualTo("2027-01-15 12:00:00");
        getAs(clinic.token(), clinic.path("/waitlist"))
                .andExpect(jsonPath("$[0].consentGivenAt").value("2027-01-15T12:00:00Z"));
    }

    /** La clinique peut saisir les coordonnées dans n'importe quel format. */
    @Test
    void comparesWithTheEntriesCreatedByTheClinic() throws Exception {
        createdId(postAs(clinic.token(), clinic.path("/waitlist"), body()
                .put("patientEmail", "Marie@Example.com").put("patientPhone", "+1 514 555-0199")
                .put("smsConsentAttested", true).put("emailConsentAttested", true)
                .without("consent").toString()));

        join(body("marie@example.com", null, "EMAIL")).andExpect(error(409, "WAITLIST_ALREADY_JOINED"));
        join(body(null, "+15145550199", "SMS")).andExpect(error(409, "WAITLIST_ALREADY_JOINED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CANCELLED", "CLAIMED"})
    void allowsJoiningAgainOnceTheEntryIsClosed(String status) throws Exception {
        join(body()).andExpect(status().isCreated());
        setStatus(status);

        join(body()).andExpect(status().isCreated());
        join(body()).andExpect(error(409, "WAITLIST_ALREADY_JOINED"));
    }

    @Test
    void theSamePatientCanJoinAnotherServiceOrClinic() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        long service = addService(clinic, "Nettoyage dentaire", 45);

        join(body()).andExpect(status().isCreated());
        join(body().put("serviceId", service)).andExpect(status().isCreated());
        postAs(null, "/api/public/clinics/clinique-laurier/waitlist",
                body().put("serviceId", other.serviceId()).toString()).andExpect(status().isCreated());
    }

    /** Une coordonnée absente des deux côtés n'est pas une coordonnée commune. */
    @Test
    void missingContactDetailsAreNotCompared() throws Exception {
        join(body("marie@example.com", null, "EMAIL")).andExpect(status().isCreated());
        join(body("paul@example.com", " ", "EMAIL")).andExpect(status().isCreated());
        join(body(null, "+15145550199", "SMS")).andExpect(status().isCreated());
        join(body("", "+15145550200", "SMS")).andExpect(status().isCreated());
    }

    @RepeatedTest(10)
    void simultaneousIdenticalRequestsCreateOneEntry() throws Exception {
        CyclicBarrier start = new CyclicBarrier(THREADS);
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        List<MockHttpServletResponse> responses = new ArrayList<>();
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                String request = body(i % 2 == 0 ? "marie@example.com" : "MARIE@example.com", null, "EMAIL")
                        .toString();
                futures.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return postAs(null, JOIN, request).andReturn().getResponse();
                }));
            }
            for (Future<MockHttpServletResponse> future : futures) {
                responses.add(future.get(30, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(responses).filteredOn(response -> response.getStatus() == 201).hasSize(1);
        assertThat(responses).filteredOn(response -> response.getStatus() == 409).hasSize(THREADS - 1)
                .allSatisfy(response -> {
                    assertThat(response.getContentType()).startsWith("application/json");
                    assertThat(json.readTree(response.getContentAsString()).get("code").asText())
                            .isEqualTo("WAITLIST_ALREADY_JOINED");
                });
        assertThat(countEntries()).isEqualTo(1);
    }

    private ResultActions join(JsonNode body) throws Exception {
        return postAs(null, JOIN, body.toString());
    }

    private ObjectNode body() {
        return body("marie@example.com", "+15145550199", "BOTH");
    }

    private ObjectNode body(String email, String phone, String channel) {
        return json.createObjectNode().put("serviceId", clinic.serviceId()).put("patientName", "Marie Gagnon")
                .put("patientEmail", email).put("patientPhone", phone).put("notifyChannel", channel)
                .put("consent", true);
    }

    private long addService(Session session, String name, int minutes) throws Exception {
        return createdId(postAs(session.token(), session.path("/services"), """
                {"name": "%s", "durationMinutes": %d}
                """.formatted(name, minutes)));
    }

    private void setStatus(String status) {
        jdbc.update("UPDATE waitlist_entries SET status = ?", status);
    }

    private int countEntries() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries", Integer.class);
    }
}
