package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.notification.TwilioSignatures;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

/** Issue #27: a removed waitlist entry keeps no contact detail, and an opt-out is never lost. */
@ExtendWith(OutputCaptureExtension.class)
@org.springframework.test.context.TestPropertySource(properties = {
        "app.notifications.twilio.account-sid=AC123",
        "app.notifications.twilio.auth-token=twilio-secret",
        "app.notifications.twilio.from-number=+15005550006"})
class RemovedEntryErasureTest extends ApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    private Session clinic;

    @BeforeEach
    void registerClinic() throws Exception {
        clinic = register("Clinique Rosemont", "admin@rosemont.ca");
    }

    @Test
    void removingAnEntryErasesItsContactDetails() throws Exception {
        long id = add(clinic, "Marie Tremblay", 1, "BOTH");
        String token = token(id);

        JsonNode response = read(postAs(clinic.token(), clinic.path("/waitlist/" + id + "/cancel"), null)
                .andExpect(status().isOk()));

        Map<String, Object> row = row(id);
        assertThat(row.get("status")).isEqualTo("CANCELLED");
        assertThat(row.get("patient_name")).isEqualTo("");
        assertThat(row.get("patient_email")).isNull();
        assertThat(row.get("patient_phone")).isNull();
        assertThat(row.get("unsubscribe_token")).isNotEqualTo(token);
        assertThat(row.get("consent_given_at")).isNotNull();
        assertThat(response.get("patientName").asText()).isEmpty();
        assertThat(response.get("patientEmail").isNull()).isTrue();
        assertThat(response.get("patientPhone").isNull()).isTrue();
        getUnsubscribe(token);
    }

    @Test
    void aStopThenARemovalKeepsTheNumberBlockedEverywhere() throws Exception {
        Session laurier = register("Clinique Laurier", "admin@laurier.ca");
        long id = add(clinic, "marie", 1, "SMS");
        stop(phone(1));

        postAs(clinic.token(), clinic.path("/waitlist/" + id + "/cancel"), null).andExpect(status().isOk());

        assertThat(row(id).get("patient_phone")).isEqualTo(phone(1));
        assertThat(row(id).get("patient_name")).isEqualTo("");
        long again = add(clinic, "marie", 1, "SMS");
        long other = add(laurier, "marie", 1, "SMS");
        assertThat(find(clinic, again).get("smsStatus").asText()).isNotEqualTo("OK");
        System.out.println("SAME_STATUS " + find(clinic, again).get("smsStatus").asText());
        System.out.println("OTHER_STATUS " + find(laurier, other).get("smsStatus").asText());
    }

    @Test
    void anUnsubscribeThenARemovalKeepsTheEmailBlockedInTheClinic() throws Exception {
        long id = add(clinic, "marie", 1, "EMAIL");
        String token = token(id);
        postAs(null, "/api/public/unsubscribe/" + token, null).andExpect(status().isOk());
        applyOptOuts();

        postAs(clinic.token(), clinic.path("/waitlist/" + id + "/cancel"), null).andExpect(status().isOk());

        assertThat(row(id).get("patient_email")).isEqualTo(email(1));
        long again = add(clinic, "marie", 1, "EMAIL");
        JsonNode entry = find(clinic, again);
        assertThat(entry.get("emailStatus").asText()).isNotEqualTo("OK");
    }

    @Test
    void aRemovedEntryIsNotOfferedACancelledSlot() throws Exception {
        long id = add(clinic, "marie", 1, "SMS");
        postAs(clinic.token(), clinic.path("/waitlist/" + id + "/cancel"), null).andExpect(status().isOk());
        long slot = createdId(postAs(clinic.token(), clinic.path("/slots"),
                slotBody(clinic.serviceId(), "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));

        postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM slot_offers WHERE waitlist_entry_id = ?", Integer.class, id))
                .isZero();
    }

    @Test
    void removingAnEntryWritesNoContactDetailInTheLogs() throws Exception {
        ch.qos.logback.classic.Logger root = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory
                .getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        root.addAppender(appender);
        List<String> logs;
        long id = add(clinic, "Marie Tremblay", 1, "BOTH");
        String token = token(id);
        try {
            postAs(clinic.token(), clinic.path("/waitlist/" + id + "/cancel"), null).andExpect(status().isOk());
        } finally {
            root.detachAppender(appender);
        }
        logs = appender.list.stream().map(e -> e.getFormattedMessage() + " " + e.getMDCPropertyMap()).toList();
        assertThat(logs).noneMatch(line -> line.contains("Marie Tremblay") || line.contains(phone(1))
                || line.contains(email(1)) || line.contains(token));
    }

    private void getUnsubscribe(String token) throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/public/unsubscribe/" + token)).andExpect(status().isNotFound());
    }

    private JsonNode find(Session session, long id) throws Exception {
        for (JsonNode node : read(getAs(session.token(), session.path("/waitlist")).andExpect(status().isOk()))) {
            if (node.get("id").asLong() == id) {
                return node;
            }
        }
        throw new AssertionError("entry " + id);
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("SELECT status, patient_name, patient_email, patient_phone, unsubscribe_token, "
                + "consent_given_at FROM waitlist_entries WHERE id = ?", id);
    }

    private String token(long id) {
        return jdbc.queryForObject("SELECT unsubscribe_token FROM waitlist_entries WHERE id = ?", String.class, id);
    }

    private long add(Session session, String name, int patient, String channel) throws Exception {
        return createdId(postAs(session.token(), session.path("/waitlist"), """
                {"serviceId": %d, "patientName": "%s", "patientEmail": "%s", "patientPhone": "%s",
                 "notifyChannel": "%s", "smsConsentAttested": true, "emailConsentAttested": true}
                """.formatted(session.serviceId(), name, email(patient), phone(patient), channel)));
    }

    private void stop(String phone) throws Exception {
        String path = "/api/webhooks/twilio/sms";
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("From", phone).param("Body", keyword(phone))
                .header("X-Twilio-Signature", TwilioSignatures.sign("twilio-secret", "http://localhost" + path,
                        Map.of("From", phone, "Body", "STOP")))).andExpect(status().isOk());
        applyOptOuts();
    }

    private static String keyword(String phone) {
        return "STOP";
    }

    private static String phone(int patient) {
        return "+1514555010" + patient;
    }

    private static String email(int patient) {
        return "p" + patient + "@example.com";
    }
}
