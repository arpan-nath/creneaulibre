package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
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
