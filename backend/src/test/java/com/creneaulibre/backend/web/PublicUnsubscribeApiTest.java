package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;

@ExtendWith(OutputCaptureExtension.class)
class PublicUnsubscribeApiTest extends ApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    private Session rosemont;
    private Session laurier;

    /** Marie waits in two clinics, with emails that only differ by their case, and Paul in one. */
    @BeforeEach
    void patients() throws Exception {
        rosemont = register("Clinique Rosemont", "admin@rosemont.ca");
        laurier = register("Clinique Laurier", "admin@laurier.ca");
        add(rosemont, "Marie", "\"marie@example.com\"", "EMAIL");
        add(laurier, "Marie", "\"Marie@Example.COM\"", "BOTH");
        add(laurier, "Paul", "\"paul@example.com\"", "EMAIL");
    }

    @Test
    void readingTheLinkChangesNothing() throws Exception {
        for (int i = 0; i < 2; i++) {
            assertAnswer(getAs(null, path(tokenOf("clinique-rosemont"))), false);
        }
        assertThat(unsubscribed()).isEmpty();
    }

    /** Each clinic is a separate sender: the patient only leaves the one that sent the email. */
    @Test
    void onlyUnsubscribesTheEmailFromTheClinicOfTheLink(CapturedOutput output) throws Exception {
        String token = tokenOf("clinique-rosemont");
        add(rosemont, "Marie again", "\" MARIE@example.com \"", "EMAIL");

        assertAnswer(postAs(null, path(token), null), true);
        // The page opened again at once, before the opt-out is applied.
        assertThat(unsubscribed()).isEmpty();
        assertAnswer(getAs(null, path(token)), true);
        applyOptOuts();

        assertThat(unsubscribed()).containsExactly("Marie", "Marie again");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE email_unsubscribed_at IS NOT NULL "
                + "AND clinic_id <> ?", Integer.class, rosemont.clinicId())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE sms_opted_out_at IS NOT NULL",
                Integer.class)).isZero();
        assertAnswer(getAs(null, path(token)), true);
        assertThat(output).doesNotContainIgnoringCase("marie@example.com").doesNotContain(token);
    }

    @Test
    void laterEntriesInheritTheUnsubscriptionInTheSameClinicOnly() throws Exception {
        postAs(null, path(tokenOf("clinique-rosemont")), null).andExpect(status().isOk());
        applyOptOuts();
        jdbc.update("UPDATE waitlist_entries SET status = 'CANCELLED'");

        add(rosemont, "by-clinic-a", "\"Marie@example.com\"", "EMAIL");
        add(laurier, "by-clinic-b", "\"Marie@example.com\"", "EMAIL");
        jdbc.update("UPDATE waitlist_entries SET status = 'CANCELLED'");
        join("clinique-rosemont", rosemont, "by-form-a");
        join("clinique-laurier", laurier, "by-form-b");

        assertThat(unsubscribed()).containsExactly("Marie", "by-clinic-a", "by-form-a");
    }

    @Test
    void recordsAnAuditLogWithoutPersonalDataForEachEntry() throws Exception {
        String token = tokenOf("clinique-rosemont");
        add(rosemont, "Marie again", "\"marie@example.com\"", "EMAIL");
        jdbc.update("DELETE FROM audit_logs");

        // Even from the browser of a signed-in user, the author is the patient, who has no account.
        postAs(laurier.token(), path(token), null).andExpect(status().isOk());
        postAs(null, path(token), null).andExpect(status().isOk());
        applyOptOuts();

        // The second request changed nothing.
        assertOptOutAudit(jdbc, "WAITLIST_EMAIL_UNSUBSCRIBED", "PUBLIC_UNSUBSCRIBE", "EMAIL",
                jdbc.queryForList("SELECT id FROM waitlist_entries WHERE clinic_id = ?", Long.class,
                        rosemont.clinicId()));
        assertThat(allAuditLogs(jdbc)).doesNotContainIgnoringCase("marie").doesNotContain(token, "5550199", "@");
    }

    @Test
    void acceptsAnyBodyAndIsIdempotent() throws Exception {
        String path = path(tokenOf("clinique-rosemont"));
        jdbc.update("UPDATE waitlist_entries SET email_unsubscribed_at = '2027-01-01 00:00:00' WHERE patient_email = "
                + "'marie@example.com'");

        assertAnswer(mockMvc.perform(post(path).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content("List-Unsubscribe=One-Click")), true);
        assertAnswer(mockMvc.perform(post(path).contentType(MediaType.MULTIPART_FORM_DATA)), true);
        assertAnswer(postAs(null, path, "{}"), true);
        assertAnswer(postAs(null, path, null), true);
        applyOptOuts();

        assertThat(jdbc.queryForObject("SELECT CAST(MIN(email_unsubscribed_at) AS CHAR(19)) FROM waitlist_entries",
                String.class)).isEqualTo("2027-01-01 00:00:00");
    }

    /**
     * The mail software calls the one-click link from its servers, without any Origin: it works whatever the allowed
     * origins. The page of the frontend, from an origin that is not allowed, records nothing. The rollback of V9 closes
     * them all for a while (docs/DEPLOYMENT.md, section 7).
     */
    @Test
    void theOneClickLinkDoesNotDependOnTheAllowedOriginsButThePageDoes() throws Exception {
        String path = path(tokenOf("clinique-rosemont"));

        mockMvc.perform(get(path).header(HttpHeaders.ORIGIN, "https://not-allowed.example"))
                .andExpect(error(403, "CORS_REJECTED"));
        mockMvc.perform(post(path).header(HttpHeaders.ORIGIN, "https://not-allowed.example"))
                .andExpect(error(403, "CORS_REJECTED"));
        assertThat(pendingUnsubscriptions()).isZero();

        assertAnswer(mockMvc.perform(post(path).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content("List-Unsubscribe=One-Click")), true);
        applyOptOuts();
        assertThat(unsubscribed()).containsExactly("Marie");
    }

    @Test
    void anEntryWithoutAnEmailOnlyUnsubscribesItself() throws Exception {
        add(rosemont, "Luc", "null", "SMS");
        String token = jdbc.queryForObject(
                "SELECT unsubscribe_token FROM waitlist_entries WHERE patient_name = 'Luc'", String.class);

        assertAnswer(getAs(null, path(token)), false);
        assertAnswer(postAs(null, path(token), null), true);
        assertAnswer(getAs(null, path(token)), true);
        // Another patient of the clinic.
        assertAnswer(getAs(null, path(tokenOfMarie())), false);
        applyOptOuts();

        assertThat(unsubscribed()).containsExactly("Luc");
        assertAnswer(getAs(null, path(token)), true);
    }

    @Test
    void anUnknownTokenIsNotFound() throws Exception {
        getAs(null, path("0".repeat(64))).andExpect(error(404, "NOT_FOUND"));
        postAs(null, path("0".repeat(64)), null).andExpect(error(404, "NOT_FOUND"));
        assertThat(unsubscribed()).isEmpty();
    }

    /** Exactly these two fields: the response says nothing about the patient. */
    private static void assertAnswer(ResultActions result, boolean unsubscribed) throws Exception {
        result.andExpect(status().isOk()).andExpect(content().json("""
                {"clinicName": "Clinique Rosemont", "emailUnsubscribed": %s}
                """.formatted(unsubscribed), JsonCompareMode.STRICT));
    }

    private static String path(String token) {
        return "/api/public/unsubscribe/" + token;
    }

    private String tokenOf(String clinicSlug) {
        return jdbc.queryForObject("""
                SELECT e.unsubscribe_token FROM waitlist_entries e JOIN clinics c ON c.id = e.clinic_id WHERE c.slug = ?
                """, String.class, clinicSlug);
    }

    private String tokenOfMarie() {
        return jdbc.queryForObject("SELECT unsubscribe_token FROM waitlist_entries WHERE patient_name = 'Marie' "
                + "AND clinic_id = ?", String.class, rosemont.clinicId());
    }

    /** Before it is applied, like after: the other entries of the email in the clinic, and no other clinic. */
    @Test
    void anUnsubscriptionNotAppliedYetIsShownForItsClinicOnly() throws Exception {
        add(rosemont, "Marie again", "\" MARIE@example.com \"", "EMAIL");
        String again = jdbc.queryForObject(
                "SELECT unsubscribe_token FROM waitlist_entries WHERE patient_name = 'Marie again'", String.class);

        postAs(null, path(tokenOfMarie()), null).andExpect(status().isOk());

        assertAnswer(getAs(null, path(again)), true);
        getAs(null, path(jdbc.queryForObject("SELECT unsubscribe_token FROM waitlist_entries "
                + "WHERE patient_name = 'Marie' AND clinic_id = ?", String.class, laurier.clinicId())))
                .andExpect(content().json("{\"clinicName\": \"Clinique Laurier\", \"emailUnsubscribed\": false}",
                        JsonCompareMode.STRICT));
    }

    /**
     * The unsubscription waits behind a request that this version does not understand: it is recorded, but the page must
     * not say that it is done. Before it, the page still offers to unsubscribe.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anUnsubscriptionBehindAnUnknownRequestIsRecordedButNotShownAsDone(boolean withClinic, CapturedOutput output)
            throws Exception {
        String path = path(tokenOfMarie());
        receiveUnknown("marie@example.com", withClinic ? rosemont.clinicId() : null, null);

        assertAnswer(getAs(null, path), false);
        assertRecorded(postAs(null, path, null));
        assertThat(pendingUnsubscriptions()).isEqualTo(1);
        assertRecorded(getAs(null, path));
        applyOptOuts();
        assertRecorded(getAs(null, path));

        assertThat(unsubscribed()).isEmpty();
        assertThat(pendingUnsubscriptions()).isEqualTo(1);
        assertThat(output).contains("OPT_OUT_NOT_APPLIED")
                .doesNotContain("UNSUBSCRIBE_NOT_RECORDED").doesNotContainIgnoringCase("marie@example.com");

        // Once an administrator has corrected it (docs/DEPLOYMENT.md, section 7).
        jdbc.update("UPDATE inbound_opt_outs SET type = 'UNSUBSCRIBE', clinic_id = ?, claimed_until = NULL "
                + "WHERE type = 'MYSTERY'", rosemont.clinicId());
        assertAnswer(getAs(null, path), true);
        applyOptOuts();
        assertThat(unsubscribed()).containsExactly("Marie");
        assertAnswer(getAs(null, path), true);
    }

    @Test
    void anUnknownRequestInAnotherClinicChangesNothing() throws Exception {
        String path = path(tokenOfMarie());
        receiveUnknown("marie@example.com", laurier.clinicId(), null);

        assertAnswer(getAs(null, path), false);
        assertAnswer(postAs(null, path, null), true);
        assertAnswer(getAs(null, path), true);
        applyOptOuts();

        assertThat(jdbc.queryForList("SELECT clinic_id FROM waitlist_entries WHERE email_unsubscribed_at IS NOT NULL",
                Long.class)).containsExactly(rosemont.clinicId());
    }

    /** What came before the unknown request does not wait for it, and what is applied stays so. */
    @Test
    void anUnsubscriptionBeforeAnUnknownRequestIsDone() throws Exception {
        String path = path(tokenOfMarie());
        postAs(null, path, null).andExpect(status().isOk());
        receiveUnknown("marie@example.com", rosemont.clinicId(), null);

        assertAnswer(getAs(null, path), true);
        assertAnswer(postAs(null, path, null), true);
        applyOptOuts();

        assertThat(unsubscribed()).containsExactly("Marie");
        assertAnswer(getAs(null, path), true);
        assertAnswer(postAs(null, path, null), true);
    }

    /** Without an email, the requests of an entry do not wait for each other. */
    @Test
    void anUnknownRequestOfAnEntryWithoutAnEmailIsNotAnUnsubscription() throws Exception {
        add(rosemont, "Luc", "null", "SMS");
        var luc = jdbc.queryForMap("SELECT id, unsubscribe_token FROM waitlist_entries WHERE patient_name = 'Luc'");
        String path = path((String) luc.get("unsubscribe_token"));
        receiveUnknown(null, rosemont.clinicId(), (Long) luc.get("id"));

        assertAnswer(getAs(null, path), false);
        assertAnswer(postAs(null, path, null), true);
        assertAnswer(getAs(null, path), true);
        applyOptOuts();

        assertThat(unsubscribed()).containsExactly("Luc");
    }

    private void receiveUnknown(String email, Long clinicId, Long entryId) {
        jdbc.update("INSERT INTO inbound_opt_outs (type, contact_key, clinic_id, entry_id, received_at) "
                + "SELECT 'MYSTERY', ?, ?, ?, COALESCE(MAX(received_at), '2026-01-01 00:00:00') FROM inbound_opt_outs",
                email, clinicId, entryId);
    }

    private int pendingUnsubscriptions() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM inbound_opt_outs WHERE type = 'UNSUBSCRIBE' "
                + "AND processed_at IS NULL", Integer.class);
    }

    /** Neither done nor busy: see UnsubscribeRecordedApiTest. */
    private static void assertRecorded(ResultActions result) throws Exception {
        result.andExpect(error(202, "UNSUBSCRIBE_RECORDED_PENDING")).andExpect(header().doesNotExist("Retry-After"));
    }

    private List<String> unsubscribed() {
        return jdbc.queryForList("SELECT patient_name FROM waitlist_entries WHERE email_unsubscribed_at IS NOT NULL "
                + "ORDER BY id", String.class);
    }

    private void join(String slug, Session clinic, String name) throws Exception {
        createdId(postAs(null, "/api/public/clinics/" + slug + "/waitlist", """
                {"serviceId": %d, "patientName": "%s", "patientEmail": "marie@example.com", "notifyChannel": "EMAIL",
                 "consent": true}
                """.formatted(clinic.serviceId(), name)));
    }

    private void add(Session clinic, String name, String email, String channel) throws Exception {
        createdId(postAs(clinic.token(), clinic.path("/waitlist"), """
                {"serviceId": %d, "patientName": "%s", "patientEmail": %s, "patientPhone": "+15145550199",
                 "notifyChannel": "%s", "smsConsentAttested": true, "emailConsentAttested": true}
                """.formatted(clinic.serviceId(), name, email, channel)));
    }
}
