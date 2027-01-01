package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.notification.TwilioSignatures;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "app.notifications.twilio.auth-token=" + TwilioWebhookApiTest.TOKEN)
class TwilioWebhookApiTest extends ApiTestSupport {

    static final String TOKEN = "twilio-secret";
    private static final String PATH = "/api/webhooks/twilio/sms";
    private static final String PHONE = "+15145550199";

    @Autowired
    private JdbcTemplate jdbc;

    private Session rosemont;
    private Session laurier;

    /** Marie waits in two clinics, and Paul in one. */
    @BeforeEach
    void patients() throws Exception {
        rosemont = register("Clinique Rosemont", "admin@rosemont.ca");
        laurier = register("Clinique Laurier", "admin@laurier.ca");
        add(rosemont, "Marie", PHONE);
        add(laurier, "Marie", "(514) 555-0199");
        add(laurier, "Paul", "+15145550100");
    }

    @ParameterizedTest
    @ValueSource(strings = {"STOP", " stop\n", "ARRET", "ARRÊT", "arrêt", "arre\u0302t", "Unsubscribe", "END", "quit",
            "CANCEL", "StopAll", "REVOKE", "revoke", "OPTOUT", " OptOut "})
    void anOptOutKeywordAppliesToTheNumberInAllTheClinics(String keyword, CapturedOutput output) throws Exception {
        receive(PHONE, keyword).andExpect(status().isOk())
                .andExpect(content().contentType("text/xml;charset=UTF-8"))
                .andExpect(content().string("<Response></Response>"));

        assertThat(optedOut()).containsExactly("Marie", "Marie");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE email_unsubscribed_at IS NOT NULL",
                Integer.class)).isZero();
        assertThat(output).doesNotContain(PHONE, "5550199", "555-0199");
    }

    /** Rows written before the phone numbers were normalized. */
    @ParameterizedTest
    @ValueSource(strings = {"514 555-0199", "1 (514) 555.0199", "+1 514\u00a0555\u20110199"})
    void alsoFindsTheNumbersThatAreNotNormalized(String stored) throws Exception {
        jdbc.update("UPDATE waitlist_entries SET patient_phone = ? WHERE patient_name = 'Marie'", stored);

        receive(PHONE, "STOP").andExpect(status().isOk());

        assertThat(optedOut()).containsExactly("Marie", "Marie");
    }

    @ParameterizedTest
    @CsvSource({"START", "unstop", "' Start '", "YES", "yes"})
    void anOptInKeywordOnlyClearsTheSmsOptOutOfTheNumber(String keyword) throws Exception {
        // The second before the START: in the same one, the opt-out would stay (OptOutInboxTest).
        jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = '2027-01-15 11:59:59', "
                + "email_unsubscribed_at = created_at");

        receive(PHONE, keyword).andExpect(status().isOk()).andExpect(content().string("<Response></Response>"));

        assertThat(optedOut()).containsExactly("Paul");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE email_unsubscribed_at IS NOT NULL",
                Integer.class)).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Merci", "please do not STOP", "STOPPER", "HELP", "YES please", "OPT OUT"})
    void anyOtherMessageChangesNothing(String body) throws Exception {
        receive(PHONE, body).andExpect(status().isOk()).andExpect(content().string("<Response></Response>"));

        assertThat(optedOut()).isEmpty();
    }

    /** With Advanced Opt-Out, Twilio says what the keyword means, including those that a clinic customized. */
    @ParameterizedTest
    @CsvSource({"STOP, Adios", "stop, Adios", "STOP, START", "STOP, ''"})
    void theOptOutTypeStopOptsOutWhateverTheText(String type, String body) throws Exception {
        receive(PHONE, body, type).andExpect(status().isOk()).andExpect(content().string("<Response></Response>"));

        assertThat(optedOut()).containsExactly("Marie", "Marie");
    }

    @ParameterizedTest
    @CsvSource({"START, Hola", "Start, STOP"})
    void theOptOutTypeStartOptsInWhateverTheText(String type, String body) throws Exception {
        jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = '2027-01-15 11:59:59'");

        receive(PHONE, body, type).andExpect(status().isOk()).andExpect(content().string("<Response></Response>"));

        assertThat(optedOut()).containsExactly("Paul");
    }

    @ParameterizedTest
    @ValueSource(strings = {"HELP", "INFO", "STOP", "START"})
    void theOptOutTypeHelpChangesNothing(String body) throws Exception {
        jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = created_at WHERE clinic_id = ?",
                rosemont.clinicId());

        receive(PHONE, body, "HELP").andExpect(status().isOk())
                .andExpect(content().string("<Response></Response>"));

        assertThat(optedOut()).containsExactly("Marie");
    }

    /** Without Advanced Opt-Out, or if Twilio ever adds a value. */
    @ParameterizedTest
    @ValueSource(strings = {"", "OTHER"})
    void anUnknownOptOutTypeFallsBackToTheKeyword(String type) throws Exception {
        receive(PHONE, "STOP", type).andExpect(status().isOk());

        assertThat(optedOut()).containsExactly("Marie", "Marie");
    }

    @Test
    void recordsAnAuditLogWithoutPersonalDataForEachEntry() throws Exception {
        // Rosemont was not the last one: Laurier sent the last SMS, and only Laurier gets the audit events.
        List<Long> marie = jdbc.queryForList("SELECT id FROM waitlist_entries WHERE patient_name = 'Marie' "
                + "AND clinic_id = ?", Long.class, laurier.clinicId());
        jdbc.update("INSERT INTO sms_dispatches (waitlist_entry_id, sent_at) "
                + "SELECT id, created_at FROM waitlist_entries WHERE id = ?", marie.get(0));

        for (String[] event : new String[][] {
                {"STOP", "WAITLIST_SMS_OPTED_OUT"}, {"START", "WAITLIST_SMS_OPTED_IN"},
                {"ARRET", "WAITLIST_SMS_OPTED_OUT"}, {"YES", "WAITLIST_SMS_OPTED_IN"}}) {
            jdbc.update("DELETE FROM audit_logs");
            // Twilio may send the same keyword twice: only the first one changes something.
            receive(PHONE, event[0]).andExpect(status().isOk());
            receive(PHONE, event[0]).andExpect(status().isOk());

            assertOptOutAudit(jdbc, event[1], "TWILIO_WEBHOOK", "SMS", marie);
            assertThat(allAuditLogs(jdbc)).doesNotContainIgnoringCase("marie").doesNotContain("5550199", "@");
        }
    }

    /** A number that is on no list is none of our business: not even its existence is logged. */
    @ParameterizedTest
    @ValueSource(strings = {"STOP", "START"})
    void aKeywordOfAnUnknownNumberIsNotLogged(String keyword, CapturedOutput output) throws Exception {
        jdbc.update("DELETE FROM audit_logs");
        String before = output.getAll();

        receive("+15145559999", keyword).andExpect(status().isOk());

        assertThat(output.getAll()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Integer.class)).isZero();
    }

    @Test
    void aKeywordOfAKnownNumberIsLoggedWithoutPersonalData(CapturedOutput output) throws Exception {
        receive(PHONE, "STOP").andExpect(status().isOk());
        receive(PHONE, "START").andExpect(status().isOk());

        assertThat(output).contains("SMS opt-out received", "SMS opt-in received")
                .doesNotContain(PHONE, "5550199", "Marie");
    }

    @Test
    void acceptsAnUnknownOrUnusableSender() throws Exception {
        for (String from : new String[] {"+15145559999", "12345", ""}) {
            receive(from, "STOP").andExpect(status().isOk());
        }
        assertThat(optedOut()).isEmpty();
    }

    @Test
    void aSecondStopKeepsTheFirstDate() throws Exception {
        jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = '2027-01-01 00:00:00' WHERE patient_name = 'Marie'");

        receive(PHONE, "STOP").andExpect(status().isOk());

        assertThat(jdbc.queryForList("SELECT DISTINCT CAST(sms_opted_out_at AS CHAR(19)) FROM waitlist_entries "
                + "WHERE patient_name = 'Marie'", String.class)).containsExactly("2027-01-01 00:00:00");
    }

    @Test
    void refusesAnUnsignedOrTamperedRequest(CapturedOutput output) throws Exception {
        Map<String, String> form = Map.of("From", PHONE, "Body", "STOP");
        String valid = TwilioSignatures.sign(TOKEN, "http://localhost" + PATH, form);

        mockMvc.perform(request(PHONE, "STOP")).andExpect(error(403, "INVALID_SIGNATURE"));
        for (String signature : new String[] {"", "abc", TwilioSignatures.sign("wrong", "http://localhost" + PATH, form),
                TwilioSignatures.sign(TOKEN, "https://example.com" + PATH, form)}) {
            mockMvc.perform(request(PHONE, "STOP").header("X-Twilio-Signature", signature))
                    .andExpect(error(403, "INVALID_SIGNATURE"));
        }
        mockMvc.perform(request("+15145550100", "STOP").header("X-Twilio-Signature", valid))
                .andExpect(error(403, "INVALID_SIGNATURE"));
        mockMvc.perform(post(PATH)).andExpect(error(403, "INVALID_SIGNATURE"));

        assertThat(optedOut()).isEmpty();
        assertThat(output).doesNotContain(PHONE);
    }

    @Test
    void onlyThePostIsPublic() throws Exception {
        mockMvc.perform(get(PATH)).andExpect(error(401, "UNAUTHORIZED"));
    }

    private ResultActions receive(String from, String body, String optOutType) throws Exception {
        String signature = TwilioSignatures.sign(TOKEN, "http://localhost" + PATH,
                Map.of("From", from, "Body", body, "OptOutType", optOutType));
        ResultActions answer = mockMvc.perform(request(from, body).param("OptOutType", optOutType)
                .header("X-Twilio-Signature", signature));
        applyRepliesOneMicrosecondApart();
        return answer;
    }

    private ResultActions receive(String from, String body) throws Exception {
        String signature = TwilioSignatures.sign(TOKEN, "http://localhost" + PATH, Map.of("From", from, "Body", body));
        ResultActions answer = mockMvc.perform(request(from, body).header("X-Twilio-Signature", signature));
        applyRepliesOneMicrosecondApart();
        return answer;
    }

    private static MockHttpServletRequestBuilder request(String from, String body) {
        return post(PATH).contentType(MediaType.APPLICATION_FORM_URLENCODED).param("From", from).param("Body", body);
    }

    private List<String> optedOut() {
        return jdbc.queryForList(
                "SELECT patient_name FROM waitlist_entries WHERE sms_opted_out_at IS NOT NULL ORDER BY id", String.class);
    }

    private void add(Session clinic, String name, String phone) throws Exception {
        createdId(postAs(clinic.token(), clinic.path("/waitlist"), """
                {"serviceId": %d, "patientName": "%s", "patientPhone": "%s", "notifyChannel": "SMS",
                 "smsConsentAttested": true}
                """.formatted(clinic.serviceId(), name, phone)));
    }
}
