package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

/** Consent recorded by the clinic, when it adds a patient or later, and by the public form. */
class WaitlistConsentApiTest extends ApiTestSupport {

    private static final String EMAIL = "marie@example.com";
    private static final String PHONE = "+15145550199";
    private static final String VERSION = "2026-12-31.v1";
    private static final String NOW = "2027-01-15 12:00:00";

    @Autowired
    private JdbcTemplate jdbc;

    private Session owner;

    @BeforeEach
    void registerClinic() throws Exception {
        owner = register("Clinique Rosemont", "admin@rosemont.ca");
    }

    // Adding a patient

    /** The attestation is required for any contact entered, even one that the chosen channel does not use. */
    @ParameterizedTest
    @CsvSource({
            "marie@example.com, ,             EMAIL, ,      ",
            "marie@example.com, ,             EMAIL, true,  ",
            "marie@example.com, ,             EMAIL, true,  false",
            ",                  +15145550199, SMS,   ,      true",
            ",                  +15145550199, SMS,   false, true",
            "marie@example.com, +15145550199, BOTH,  true,  ",
            "marie@example.com, +15145550199, BOTH,  ,      true",
            "marie@example.com, +15145550199, EMAIL, ,      true",
            "marie@example.com, +15145550199, SMS,   true,  "})
    void refusesAContactWithoutAnAttestation(String email, String phone, String channel, Boolean sms, Boolean mail)
            throws Exception {
        add(owner, body(email, phone, channel, sms, mail)).andExpect(error(400, "CONSENT_REQUIRED"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Integer.class)).isZero();
    }

    @Test
    void recordsWhoAttestedTheConsentAndWhen() throws Exception {
        Session staff = addStaff(owner, "reception@rosemont.ca");
        jdbc.update("DELETE FROM audit_logs");

        long id = createdId(add(staff, body(EMAIL, PHONE, "BOTH", true, true))
                .andExpect(jsonPath("$.smsStatus").value("OK")).andExpect(jsonPath("$.emailStatus").value("OK"))
                .andExpect(jsonPath("$.consentGivenAt").value("2027-01-15T12:00:00Z")));

        assertThat(consentOf(id)).containsExactlyInAnyOrderEntriesOf(consent(NOW, NOW, "CLINIC_ATTESTED"));
        assertThat(jdbc.queryForObject("SELECT consent_recorded_by_user_id FROM waitlist_entries", Long.class))
                .isEqualTo(userId("reception@rosemont.ca"));
        assertThat(jdbc.queryForObject("SELECT unsubscribe_token FROM waitlist_entries", String.class))
                .matches("[0-9a-f]{64}");
        assertAudit("WAITLIST_CONSENT_RECORDED", id, """
                {"serviceId": %d, "consentSource": "CLINIC_ATTESTED", "consentTextVersion": "%s",
                 "channels": ["EMAIL", "SMS"]}
                """.formatted(owner.serviceId(), VERSION));
    }

    @Test
    void anAbsentContactHasNoConsent() throws Exception {
        long id = createdId(add(owner, body(null, PHONE, "SMS", true, true))
                .andExpect(jsonPath("$.smsStatus").value("OK"))
                .andExpect(jsonPath("$.emailStatus").value("NOT_PROVIDED")));

        assertThat(consentOf(id)).containsExactlyInAnyOrderEntriesOf(consent(NOW, null, "CLINIC_ATTESTED"));
        assertAudit("WAITLIST_CONSENT_RECORDED", id, """
                {"serviceId": %d, "consentSource": "CLINIC_ATTESTED", "consentTextVersion": "%s", "channels": ["SMS"]}
                """.formatted(owner.serviceId(), VERSION));
    }

    /** Another spelling of the contact does not get around an opt-out of the same clinic. */
    @Test
    void addingAPatientAgainKeepsTheirOptOut() throws Exception {
        add(owner, body(EMAIL, PHONE, "BOTH", true, true)).andExpect(status().isCreated());
        jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = created_at, email_unsubscribed_at = created_at, "
                + "status = 'CANCELLED', patient_phone = '514 555-0199'");

        add(owner, body("Marie@Example.com", "514.555.0199", "BOTH", true, true)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.smsStatus").value("OPTED_OUT"))
                .andExpect(jsonPath("$.emailStatus").value("OPTED_OUT"));
        add(owner, body("paul@example.com", "+15145550100", "BOTH", true, true)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.smsStatus").value("OK")).andExpect(jsonPath("$.emailStatus").value("OK"));
    }

    /** The email may still be used by another clinic; the phone may not, but that clinic must not learn why. */
    @Test
    void anotherClinicDoesNotLearnAboutAnOptOut() throws Exception {
        add(owner, body(EMAIL, PHONE, "BOTH", true, true)).andExpect(status().isCreated());
        jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = created_at, email_unsubscribed_at = created_at");
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        long added = createdId(add(other, body(EMAIL, PHONE, "BOTH", true, true))
                .andExpect(jsonPath("$.smsStatus").value("UNAVAILABLE")).andExpect(jsonPath("$.emailStatus").value("OK")));
        jdbc.update("UPDATE waitlist_entries SET status = 'CANCELLED' WHERE id = ?", added);
        createdId(postAs(null, "/api/public/clinics/clinique-laurier/waitlist",
                body(EMAIL, PHONE, "BOTH", null, null).put("serviceId", other.serviceId()).put("consent", true)
                        .toString()));

        getAs(other.token(), other.path("/waitlist"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[*].smsStatus", contains("UNAVAILABLE", "UNAVAILABLE")))
                .andExpect(jsonPath("$[*].emailStatus", contains("OK", "OK")));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE clinic_id = ? AND "
                + "((sms_opted_out_at IS NOT NULL AND sms_opt_out_hidden = FALSE) OR email_unsubscribed_at IS NOT NULL)",
                Integer.class, other.clinicId())).isZero();
    }

    @ParameterizedTest
    @CsvSource({
            "marie@example.com,  514/555-0199, INVALID_CONTACT", "marie@example.com,  555-0199,     INVALID_CONTACT",
            "marie@example.com,  +15140550199, INVALID_CONTACT", "marie@example.com,  +10145550199, INVALID_CONTACT",
            "marie@example.com,  +1514555019,  INVALID_CONTACT", "not-an-email,       +15145550199, INVALID_CONTACT",
            "a@b@example.com,    +15145550199, INVALID_CONTACT", "marie@example,      +15145550199, INVALID_CONTACT",
            "marie@example..com, +15145550199, INVALID_CONTACT"})
    void refusesAContactThatCannotBeNormalized(String email, String phone, String code) throws Exception {
        for (String channel : List.of("BOTH", "EMAIL", "SMS")) {
            add(owner, body(email, phone, channel, true, true)).andExpect(error(400, code));
            // Whether or not the consent is attested.
            add(owner, body(email, phone, channel, null, null)).andExpect(error(400, code));
            postAs(null, "/api/public/clinics/clinique-rosemont/waitlist", body(email, phone, channel, null, null)
                    .put("serviceId", owner.serviceId()).put("consent", true).toString())
                    .andExpect(error(400, code));
        }

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries", Integer.class)).isZero();
    }

    /** The limits of the columns: an endless contact is invalid, not a server error. */
    @Test
    void refusesAnEndlessContact() throws Exception {
        add(owner, body(null, "5".repeat(10_000), "SMS", true, true)).andExpect(error(400, "INVALID_CONTACT"));
        add(owner, body("x".repeat(250) + "@example.com", null, "EMAIL", true, true))
                .andExpect(error(400, "INVALID_CONTACT"));
    }

    // Public form

    @ParameterizedTest
    @CsvSource({"BOTH, true, true", "EMAIL, false, true", "SMS, true, false"})
    void thePublicFormRecordsTheConsentForTheChosenChannels(String channel, boolean sms, boolean email)
            throws Exception {
        long id = createdId(join(channel));

        assertThat(consentOf(id)).containsExactlyInAnyOrderEntriesOf(
                consent(sms ? NOW : null, email ? NOW : null, "PATIENT_FORM"));
        assertThat(jdbc.queryForMap("SELECT consent_recorded_by_user_id AS author FROM waitlist_entries"))
                .containsEntry("author", null);
        getAs(owner.token(), owner.path("/waitlist"))
                .andExpect(jsonPath("$[0].smsStatus").value(sms ? "OK" : "NO_CONSENT"))
                .andExpect(jsonPath("$[0].emailStatus").value(email ? "OK" : "NO_CONSENT"));
    }

    /** Anyone can type the contact of somebody else in the form: it must not cancel their opt-out. */
    @Test
    void thePublicFormKeepsAnOptOut() throws Exception {
        createdId(join("BOTH"));
        jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = created_at, email_unsubscribed_at = created_at, "
                + "status = 'CANCELLED'");

        createdId(join("BOTH"));

        getAs(owner.token(), owner.path("/waitlist"))
                .andExpect(jsonPath("$[1].smsStatus").value("OPTED_OUT"))
                .andExpect(jsonPath("$[1].emailStatus").value("OPTED_OUT"));
    }

    // Later attestation

    @ParameterizedTest
    @ValueSource(strings = {"SMS", "EMAIL"})
    void attestsOneChannelLater(String channel) throws Exception {
        long id = withoutConsent();
        Session staff = addStaff(owner, "reception@rosemont.ca");
        jdbc.update("DELETE FROM audit_logs");
        boolean sms = channel.equals("SMS");

        attest(staff, id, channel, "true").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.consentGivenAt").value("2027-01-15T12:00:00Z"))
                .andExpect(jsonPath("$.smsStatus").value(sms ? "OK" : "NO_CONSENT"))
                .andExpect(jsonPath("$.emailStatus").value(sms ? "NO_CONSENT" : "OK"));

        assertThat(consentOf(id)).containsExactlyInAnyOrderEntriesOf(
                consent(sms ? NOW : null, sms ? null : NOW, "CLINIC_ATTESTED"));
        assertThat(jdbc.queryForObject("SELECT consent_recorded_by_user_id FROM waitlist_entries", Long.class))
                .isEqualTo(userId("reception@rosemont.ca"));
        assertAudit("WAITLIST_CONSENT_ATTESTED", id, """
                {"channel": "%s", "consentSource": "CLINIC_ATTESTED", "consentTextVersion": "%s"}
                """.formatted(channel, VERSION));
    }

    @Test
    void theFirstConsentDateIsKept() throws Exception {
        long id = withoutConsent();
        jdbc.update("UPDATE waitlist_entries SET consent_given_at = '2027-01-01 00:00:00'");

        attest(owner, id, "SMS", "true").andExpect(status().isOk())
                .andExpect(jsonPath("$.consentGivenAt").value("2027-01-01T00:00:00Z"));
    }

    @Test
    void refusesAnIncompleteAttestation() throws Exception {
        long id = withoutConsent();

        for (String attested : new String[] {"false", "null"}) {
            attest(owner, id, "SMS", attested).andExpect(error(400, "CONSENT_REQUIRED"));
        }
        consent(owner, id, "{\"channel\": \"SMS\"}").andExpect(error(400, "CONSENT_REQUIRED"));
        consent(owner, id, "{\"consentAttested\": true}").andExpect(error(400, "VALIDATION_ERROR"));
        attest(owner, id, "BOTH", "true").andExpect(error(400, "MALFORMED_REQUEST"));
        assertUnchanged(id);
    }

    @Test
    void isIsolatedBetweenClinics() throws Exception {
        long id = withoutConsent();
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        attest(null, id, "SMS", "true").andExpect(error(401, "UNAUTHORIZED"));
        postAs(other.token(), owner.path("/waitlist/" + id + "/consent"), attestation("SMS", "true"))
                .andExpect(error(403, "FORBIDDEN"));
        attest(other, id, "SMS", "true").andExpect(error(404, "NOT_FOUND"));
        attest(owner, 999_999, "SMS", "true").andExpect(error(404, "NOT_FOUND"));
        assertUnchanged(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLAIMED", "CANCELLED"})
    void refusesAClosedEntry(String status) throws Exception {
        long id = withoutConsent();
        jdbc.update("UPDATE waitlist_entries SET status = ?", status);

        attest(owner, id, "SMS", "true").andExpect(error(409, "WAITLIST_ENTRY_INELIGIBLE"));
        assertUnchanged(id);
    }

    @ParameterizedTest
    @CsvSource({"SMS, sms_opted_out_at", "EMAIL, email_unsubscribed_at"})
    void neverReactivatesAChannel(String channel, String column) throws Exception {
        long id = withoutConsent();
        jdbc.update("UPDATE waitlist_entries SET " + column + " = created_at");

        attest(owner, id, channel, "true").andExpect(error(409, "CHANNEL_OPTED_OUT"));
        assertUnchanged(id);
        attest(owner, id, channel.equals("SMS") ? "EMAIL" : "SMS", "true").andExpect(status().isOk());
    }

    @ParameterizedTest
    @CsvSource({"SMS, sms_opted_out_at", "EMAIL, email_unsubscribed_at"})
    void refusesAContactOptedOutInAnotherEntryOfTheClinic(String channel, String column) throws Exception {
        add(owner, body("MARIE@example.com", PHONE, "BOTH", true, true)).andExpect(status().isCreated());
        long id = withoutConsent();
        jdbc.update("UPDATE waitlist_entries SET " + column + " = created_at WHERE id <> ?", id);

        attest(owner, id, channel, "true").andExpect(error(409, "CHANNEL_OPTED_OUT"));
        assertUnchanged(id);
    }

    /** Another clinic is refused with a neutral error, which does not reveal the opt-out. */
    @ParameterizedTest
    @CsvSource({"SMS, sms_opted_out_at", "EMAIL, email_unsubscribed_at"})
    void anOptOutInAnotherClinicIsNotRevealed(String channel, String column) throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        add(other, body(EMAIL, PHONE, "BOTH", true, true)).andExpect(status().isCreated());
        long id = withoutConsent();
        jdbc.update("UPDATE waitlist_entries SET " + column + " = created_at WHERE id <> ?", id);

        if (channel.equals("SMS")) {
            attest(owner, id, channel, "true").andExpect(error(409, "CHANNEL_UNAVAILABLE"));
            assertUnchanged(id);
        } else {
            attest(owner, id, channel, "true").andExpect(status().isOk())
                    .andExpect(jsonPath("$.emailStatus").value("OK"));
        }
    }

    /** Stored before the contacts were validated. */
    @ParameterizedTest
    @CsvSource({
            "SMS,   patient_phone, 514/555-0199, INVALID_CONTACT", "SMS,   patient_phone, 555-0199,        INVALID_CONTACT",
            "SMS,   patient_phone, +15140550199, INVALID_CONTACT",
            "EMAIL, patient_email, not-an-email, INVALID_CONTACT", "EMAIL, patient_email, a@b@example.com, INVALID_CONTACT"})
    void refusesAStoredContactThatCannotBeNormalized(String channel, String column, String contact, String code)
            throws Exception {
        long id = withoutConsent();
        jdbc.update("UPDATE waitlist_entries SET " + column + " = ?", contact);

        attest(owner, id, channel, "true").andExpect(error(400, code));
        assertUnchanged(id);
        attest(owner, id, channel.equals("SMS") ? "EMAIL" : "SMS", "true").andExpect(status().isOk());
    }

    /** The consent given by the patient is a better proof than what the clinic says. */
    @ParameterizedTest
    @CsvSource({"SMS, EMAIL", "EMAIL, SMS"})
    void anAttestationKeepsTheConsentOfThePatient(String chosen, String other) throws Exception {
        long id = createdId(join(chosen));
        jdbc.update("UPDATE waitlist_entries SET consent_given_at = '2027-01-01 00:00:00', "
                + "consent_text_version = 'v1-legacy', " + chosen + "_consent_at = '2027-01-01 00:00:00'");

        attest(owner, id, chosen, "true").andExpect(status().isOk());
        assertPatientConsent(id, chosen, null);
        attest(owner, id, other, "true").andExpect(status().isOk())
                .andExpect(jsonPath("$.smsStatus").value("OK")).andExpect(jsonPath("$.emailStatus").value("OK"));
        assertPatientConsent(id, chosen, NOW);
    }

    private void assertPatientConsent(long id, String chosen, String attestedAt) {
        String patient = "2027-01-01 00:00:00";
        boolean sms = chosen.equals("SMS");
        assertThat(consentOf(id))
                .containsEntry("source", "PATIENT_FORM").containsEntry("version", "v1-legacy")
                .containsEntry("given", patient)
                .containsEntry("sms", sms ? patient : attestedAt).containsEntry("email", sms ? attestedAt : patient);
        assertThat(jdbc.queryForMap("SELECT consent_recorded_by_user_id AS author FROM waitlist_entries"))
                .containsEntry("author", null);
    }

    @ParameterizedTest
    @CsvSource({"SMS, patient_phone", "EMAIL, patient_email"})
    void refusesAChannelWithoutAContact(String channel, String column) throws Exception {
        long id = withoutConsent();
        jdbc.update("UPDATE waitlist_entries SET " + column + " = ' '");

        attest(owner, id, channel, "true").andExpect(error(409, "CONTACT_NOT_PROVIDED"));
        assertUnchanged(id);
    }

    private ResultActions add(Session clinic, ObjectNode body) throws Exception {
        return postAs(clinic.token(), clinic.path("/waitlist"),
                body.put("serviceId", clinic.serviceId()).toString());
    }

    private ObjectNode body(String email, String phone, String channel, Boolean sms, Boolean mail) {
        return json.createObjectNode().put("patientName", "Marie Gagnon").put("patientEmail", email)
                .put("patientPhone", phone).put("notifyChannel", channel)
                .put("smsConsentAttested", sms).put("emailConsentAttested", mail);
    }

    private ResultActions join(String channel) throws Exception {
        return postAs(null, "/api/public/clinics/clinique-rosemont/waitlist",
                body(EMAIL, PHONE, channel, null, null).put("serviceId", owner.serviceId()).put("consent", true)
                        .toString());
    }

    /** Entry added by a clinic before the consent was recorded. */
    private long withoutConsent() throws Exception {
        long id = createdId(add(owner, body(EMAIL, PHONE, "BOTH", true, true)));
        jdbc.update("""
                UPDATE waitlist_entries SET sms_consent_at = NULL, email_consent_at = NULL, consent_given_at = NULL,
                    consent_source = NULL, consent_text_version = NULL, consent_recorded_by_user_id = NULL
                WHERE id = ?""", id);
        jdbc.update("DELETE FROM audit_logs");
        return id;
    }

    private void assertUnchanged(long id) {
        assertThat(consentOf(id).values()).containsOnlyNulls();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Integer.class)).isZero();
    }

    private ResultActions attest(Session clinic, long id, String channel, String attested) throws Exception {
        return consent(clinic, id, attestation(channel, attested));
    }

    private static String attestation(String channel, String attested) {
        return "{\"channel\": \"%s\", \"consentAttested\": %s}".formatted(channel, attested);
    }

    private ResultActions consent(Session clinic, long id, String body) throws Exception {
        return postAs(clinic == null ? null : clinic.token(),
                (clinic == null ? owner : clinic).path("/waitlist/" + id + "/consent"), body);
    }

    private Map<String, Object> consentOf(long id) {
        return jdbc.queryForMap("""
                SELECT CAST(sms_consent_at AS CHAR(19)) AS sms, CAST(email_consent_at AS CHAR(19)) AS email,
                    CAST(consent_given_at AS CHAR(19)) AS given, consent_source AS source, consent_text_version AS version
                FROM waitlist_entries WHERE id = ?""", id);
    }

    private static Map<String, Object> consent(String sms, String email, String source) {
        Map<String, Object> consent = new java.util.HashMap<>();
        consent.put("sms", sms);
        consent.put("email", email);
        consent.put("given", NOW);
        consent.put("source", source);
        consent.put("version", VERSION);
        return consent;
    }

    /** The metadata is compared exactly: it holds no data about the patient. */
    private void assertAudit(String action, long entryId, String metadata) throws Exception {
        JsonNode logs = read(getAs(owner.token(), "/api/v1/audit-logs")).get("items");
        assertThat(logs).singleElement().satisfies(log -> {
            assertThat(log.get("action").asText()).isEqualTo(action);
            assertThat(log.get("entityType").asText()).isEqualTo("WAITLIST_ENTRY");
            assertThat(log.get("entityId").asLong()).isEqualTo(entryId);
            assertThat(log.get("metadata")).isEqualTo(json.readTree(metadata));
        });
    }

    private long userId(String email) {
        return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
    }
}
