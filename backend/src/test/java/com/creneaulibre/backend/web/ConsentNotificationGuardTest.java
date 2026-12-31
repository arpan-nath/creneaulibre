package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.notification.ConsentGatedNotificationSender;
import com.creneaulibre.backend.notification.OfferNotification;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.notification.TwilioSignatures;
import com.creneaulibre.backend.service.OfferExpirationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;

/**
 * No message without consent nor after an opt-out, whatever the way it is sent. Observed where it matters: these are the
 * HTTP requests received by local stand-ins for Twilio and Resend, with the real senders.
 */
@ExtendWith(OutputCaptureExtension.class)
class ConsentNotificationGuardTest extends ApiTestSupport {

    private static final Pattern TWILIO_RECIPIENT = Pattern.compile("(?:^|&)To=([^&]*)");
    private static final List<String> RECIPIENTS = new CopyOnWriteArrayList<>();
    private static volatile String twilioError;
    private static HttpServer server;

    /** Null: the messages are sent at once. */
    private static volatile Queue<Runnable> delayed;

    @TestBean(name = "notificationExecutor")
    private TaskExecutor executor;

    static TaskExecutor executor() {
        return task -> {
            Queue<Runnable> queue = delayed;
            if (queue == null) {
                task.run();
            } else {
                queue.add(task);
            }
        };
    }

    @DynamicPropertySource
    static void providers(DynamicPropertyRegistry registry) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String error = null;
            if (exchange.getRequestURI().getPath().equals("/emails")) {
                RECIPIENTS.add(new ObjectMapper().readTree(body).get("to").get(0).asText());
            } else {
                Matcher to = TWILIO_RECIPIENT.matcher(body);
                RECIPIENTS.add(to.find() ? URLDecoder.decode(to.group(1), StandardCharsets.UTF_8) : "?");
                error = twilioError;
            }
            byte[] response = (error == null ? "{}" : error).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(error == null ? 201 : 400, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        String url = "http://localhost:" + server.getAddress().getPort();
        registry.add("app.notifications.twilio.account-sid", () -> "AC123");
        registry.add("app.notifications.twilio.auth-token", () -> "twilio-secret");
        registry.add("app.notifications.twilio.from-number", () -> "+15005550006");
        registry.add("app.notifications.twilio.base-url", () -> url);
        registry.add("app.notifications.resend.api-key", () -> "re_secret");
        registry.add("app.notifications.resend.from-email", () -> "offres@example.com");
        registry.add("app.notifications.resend.base-url", () -> url);
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    @Autowired
    private ConsentGatedNotificationSender gate;

    @Autowired
    private OfferExpirationService expiration;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ConfigurableListableBeanFactory beans;

    private Session clinic;
    private int patients;

    @BeforeEach
    void registerClinic() throws Exception {
        RECIPIENTS.clear();
        delayed = null;
        twilioError = null;
        patients = 0;
        clinic = register("Clinique Rosemont", "admin@rosemont.ca");
    }

    @Test
    void aCancellationOnlyNotifiesTheConsentingChannels() throws Exception {
        addOneOfEach();
        long slot = bookedSlot();
        JsonNode preview = read(getAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel-preview")));

        cancel(slot, 4);

        assertOnlyConsentingChannelsNotified();
        List<String> announced = new ArrayList<>();
        preview.get("recipients").forEach(recipient -> announced.add(
                recipient.get("patientName").asText() + " " + recipient.get("channel").asText()));
        assertThat(announced).containsExactly(
                "both-ok BOTH", "sms-only-consent SMS", "sms-stopped EMAIL", "email-unsubscribed SMS");
        assertThat(jdbc.queryForList("SELECT status FROM waitlist_entries WHERE patient_name IN "
                + "('no-consent', 'opted-out', 'wrong-channel')", String.class)).containsOnly("WAITING");
    }

    @Test
    void theFollowingWavesOnlyNotifyTheConsentingChannels() throws Exception {
        add("first", "BOTH");
        long slot = bookedSlot();
        cancel(slot, 1);
        RECIPIENTS.clear();
        addOneOfEach();

        for (int wave = 0; wave < 4; wave++) {
            jdbc.update("UPDATE slot_offers SET expires_at = '2027-01-15 12:00:00'");
            expiration.expireDue();
        }

        assertOnlyConsentingChannelsNotified();
    }

    /** A claim sends no message at all, neither to the winner nor to the others. */
    @Test
    void aClaimNotifiesNobody() throws Exception {
        add("winner", "BOTH");
        add("loser", "BOTH");
        long slot = bookedSlot();
        cancel(slot, 2);
        assertThat(RECIPIENTS).hasSize(4);
        RECIPIENTS.clear();
        jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = created_at, email_consent_at = NULL");

        String token = jdbc.queryForObject("SELECT o.token FROM slot_offers o JOIN waitlist_entries e "
                + "ON e.id = o.waitlist_entry_id WHERE e.patient_name = 'winner'", String.class);
        postAs(null, "/api/public/offers/" + token + "/claim", null).andExpect(status().isOk());
        expiration.expireDue();

        assertThat(RECIPIENTS).isEmpty();
    }

    @Test
    void aDemoClinicSendsNothing() throws Exception {
        clinic = demo();
        add("visitor", "BOTH");

        cancel(bookedSlot(), 3);

        assertThat(RECIPIENTS).isEmpty();
    }

    /** The offer is already committed, and its messages are waiting for a thread. */
    @Test
    void anOptOutAppliesToTheMessagesAlreadyQueued() throws Exception {
        add("marie", "BOTH");
        delayed = new ConcurrentLinkedQueue<>();
        cancel(bookedSlot(), 1);
        assertThat(delayed).hasSize(2);

        stop(phone(1));
        unsubscribeFrom(clinic, "marie");
        delayed.forEach(Runnable::run);

        assertThat(RECIPIENTS).isEmpty();
    }

    // The gate alone, as if the selection of the patients had failed

    @ParameterizedTest
    @EnumSource(Channel.class)
    void theGateLetsAConsentingChannelThrough(Channel channel) throws Exception {
        long id = add("marie", "BOTH");

        gate.send(notification(channel, id, contact(channel, 1)));

        assertThat(RECIPIENTS).containsExactly(contact(channel, 1));
    }

    @ParameterizedTest
    @EnumSource(Channel.class)
    void theGateRefusesAChannelWithoutConsentOrOptedOut(Channel channel, CapturedOutput output) throws Exception {
        String prefix = channel == Channel.SMS ? "sms" : "email";
        String optOut = channel == Channel.SMS ? "sms_opted_out_at" : "email_unsubscribed_at";
        long id = add("marie", "BOTH");
        OfferNotification notification = notification(channel, id, contact(channel, 1));

        jdbc.update("UPDATE waitlist_entries SET " + prefix + "_consent_at = NULL");
        gate.send(notification);
        jdbc.update("UPDATE waitlist_entries SET " + prefix + "_consent_at = created_at, " + optOut + " = created_at");
        gate.send(notification);

        assertThat(RECIPIENTS).isEmpty();
        assertThat(output).contains("entry " + id).contains("channel " + channel)
                .doesNotContain(phone(1), email(1), "marie", "/claim/", "/unsubscribe/");
    }

    /** Opt-outs are about a person, not about an entry, however the contact was typed. */
    @ParameterizedTest
    @EnumSource(Channel.class)
    void theGateRefusesAContactOptedOutInAnotherEntryOfTheClinic(Channel channel) throws Exception {
        long id = add("marie", "BOTH");
        patients = 0;
        optOutWithAnotherSpelling(add("marie", "BOTH"));

        gate.send(notification(channel, id, contact(channel, 1)));

        assertThat(RECIPIENTS).isEmpty();
    }

    /** All the clinics share the phone number that receives the STOP; an unsubscribe link is about one clinic. */
    @Test
    void anOptOutInAnotherClinicOnlyBlocksTheSms() throws Exception {
        long id = add("marie", "BOTH");
        clinic = register("Clinique Laurier", "admin@laurier.ca");
        patients = 0;
        optOutWithAnotherSpelling(add("marie", "BOTH"));

        gate.send(notification(Channel.SMS, id, phone(1)));
        assertThat(RECIPIENTS).isEmpty();

        gate.send(notification(Channel.EMAIL, id, email(1)));
        assertThat(RECIPIENTS).containsExactly(email(1));
    }

    private void optOutWithAnotherSpelling(long id) {
        set(id, "patient_phone = '(514) 555-0101', patient_email = 'P1@Example.COM', "
                + "sms_opted_out_at = created_at, email_unsubscribed_at = created_at");
    }

    /** From the link of clinic A to the messages of both clinics, for the entries of before and after. */
    @Test
    void unsubscribingFromOneClinicDoesNotStopTheEmailsOfAnother() throws Exception {
        Session rosemont = clinic;
        Session laurier = register("Clinique Laurier", "admin@laurier.ca");
        addMarieTo(rosemont, "EMAIL");
        addMarieTo(laurier, "EMAIL");

        unsubscribeFrom(rosemont, "marie");
        addMarieTo(rosemont, "EMAIL");
        addMarieTo(laurier, "EMAIL");

        clinic = rosemont;
        cancel(bookedSlot(), 0);
        for (long id : idsIn(rosemont)) {
            gate.send(notification(Channel.EMAIL, id, email(1)));
        }
        assertThat(RECIPIENTS).isEmpty();
        clinic = laurier;
        cancel(bookedSlot(), 2);
        assertThat(RECIPIENTS).containsExactly(email(1), email(1));
    }

    @Test
    void aStopBlocksTheSmsOfAllTheClinics() throws Exception {
        Session rosemont = clinic;
        Session laurier = register("Clinique Laurier", "admin@laurier.ca");
        addMarieTo(rosemont, "SMS");
        addMarieTo(laurier, "SMS");

        stop(phone(1));
        addMarieTo(rosemont, "SMS");
        addMarieTo(laurier, "SMS");

        for (Session session : List.of(rosemont, laurier)) {
            clinic = session;
            postAs(clinic.token(), clinic.path("/slots/" + bookedSlot() + "/cancel"), null).andExpect(status().isOk());
            for (long id : idsIn(session)) {
                gate.send(notification(Channel.SMS, id, phone(1)));
            }
        }
        assertThat(RECIPIENTS).isEmpty();
    }

    /** Clinic B sees an ordinary patient, everywhere, but the patient receives nothing. */
    @Test
    void aStopInAnotherClinicIsAppliedWithoutBeingRevealed() throws Exception {
        addMarieTo(clinic, "SMS");
        stop(phone(1));
        clinic = register("Clinique Laurier", "admin@laurier.ca");

        String created = postAs(clinic.token(), clinic.path("/waitlist"), entry(clinic, "marie", "SMS", 1))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.smsStatus").value("OK"))
                .andReturn().getResponse().getContentAsString();
        assertThat(created).doesNotContain("OPTED_OUT");
        getAs(clinic.token(), clinic.path("/waitlist")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].smsStatus").value("OK"));
        long slot = bookedSlot();
        getAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel-preview")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEligible").value(1));
        cancel(slot, 1);

        assertThat(RECIPIENTS).isEmpty();

        // A new STOP is about the entry of clinic B too, which then sees it.
        stop(phone(1));
        getAs(clinic.token(), clinic.path("/waitlist")).andExpect(jsonPath("$[0].smsStatus").value("OPTED_OUT"));
    }

    /** Such a contact cannot be compared with the opt-outs, even if it is the one of the entry. */
    @ParameterizedTest
    @CsvSource({"SMS, patient_phone, 514/555-0199", "SMS, patient_phone, +15140550199",
            "SMS, patient_phone, +1514555019", "EMAIL, patient_email, not-an-email",
            "EMAIL, patient_email, a@b@example.com"})
    void refusesAContactThatCannotBeNormalized(Channel channel, String column, String contact, CapturedOutput output)
            throws Exception {
        long id = add("marie", channel.name());
        jdbc.update("UPDATE waitlist_entries SET " + column + " = ?", contact);

        gate.send(notification(channel, id, contact));
        assertThat(output).contains("entry " + id + ", channel " + channel);
        // The patient keeps their turn, since they cannot be reached.
        cancel(bookedSlot(), 0);

        assertThat(RECIPIENTS).isEmpty();
        assertThat(output).doesNotContain(contact, "marie");
    }

    /** The consent was given for another contact, or cannot be checked. */
    @ParameterizedTest
    @EnumSource(Channel.class)
    void theGateRefusesWhatItCannotCheck(Channel channel) throws Exception {
        long id = add("marie", "BOTH");

        gate.send(notification(channel, id, contact(channel, 2)));
        gate.send(notification(channel, 999_999L, contact(channel, 1)));
        gate.send(notification(channel, null, contact(channel, 1)));

        assertThat(RECIPIENTS).isEmpty();
    }

    /** Nothing else may use the sender of the providers directly. */
    @Test
    void theGateIsTheOnlyWayToTheProviders() {
        assertThat(beans.getDependentBeans("notificationSender")).containsExactly("consentGatedNotificationSender");
    }

    @Test
    void anOptOutReportedByTwilioIsRecordedForAllTheClinics(CapturedOutput output) throws Exception {
        add("marie", "SMS");
        Session other = clinic;
        clinic = register("Clinique Laurier", "admin@laurier.ca");
        patients = 0;
        add("marie", "SMS");
        twilioError = "{\"code\": 21610, \"message\": \"Attempt to send to unsubscribed recipient " + phone(1) + "\"}";

        long slot = bookedSlot();
        jdbc.update("DELETE FROM audit_logs");
        cancel(slot, 1);

        assertThat(RECIPIENTS).containsExactly(phone(1));
        assertThat(jdbc.update("DELETE FROM audit_logs WHERE action = 'SLOT_CANCELLED'")).isEqualTo(1);
        assertOptOutAudit(jdbc, "WAITLIST_SMS_CARRIER_OPT_OUT_21610", "TWILIO_21610", "SMS",
                jdbc.queryForList("SELECT id FROM waitlist_entries", Long.class));
        assertThat(allAuditLogs(jdbc)).doesNotContain("555010", "@", "marie");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE sms_opted_out_at IS NOT NULL "
                + "AND email_unsubscribed_at IS NULL", Integer.class)).isEqualTo(2);
        clinic = other;
        cancel(bookedSlot(), 0);
        assertThat(RECIPIENTS).hasSize(1);
        assertThat(output).contains("21610").doesNotContain(phone(1), "unsubscribed recipient");
    }

    /** The four events, as the owner of the clinic reads them. */
    @Test
    void theOwnerReadsEachOptOutAndOptInInTheAuditLog() throws Exception {
        long id = add("marie", "BOTH");
        long slot = bookedSlot();
        String token = jdbc.queryForObject("SELECT unsubscribe_token FROM waitlist_entries", String.class);
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        reply(phone(1), "STOP");
        reply(phone(1), "START");
        twilioError = "{\"code\": 21610}";
        cancel(slot, 1);
        unsubscribeFrom(clinic, "marie");

        assertAuditLog(id, "WAITLIST_SMS_OPTED_OUT", "TWILIO_WEBHOOK", "SMS", token);
        assertAuditLog(id, "WAITLIST_SMS_OPTED_IN", "TWILIO_WEBHOOK", "SMS", token);
        assertAuditLog(id, "WAITLIST_SMS_CARRIER_OPT_OUT_21610", "TWILIO_21610", "SMS", token);
        assertAuditLog(id, "WAITLIST_EMAIL_UNSUBSCRIBED", "PUBLIC_UNSUBSCRIBE", "EMAIL", token);
        getAs(other.token(), "/api/v1/audit-logs").andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    /** The whole log is compared, so that it cannot hold anything about the patient. */
    private void assertAuditLog(long entryId, String action, String source, String channel, String token)
            throws Exception {
        JsonNode page = read(getAs(clinic.token(), "/api/v1/audit-logs?action=" + action).andExpect(status().isOk()));
        assertThat(page.get("items")).singleElement().satisfies(log -> assertThat(log).isEqualTo(json.readTree("""
                {"id": %s, "action": "%s", "entityType": "WAITLIST_ENTRY", "entityId": %d, "actorUserId": null,
                 "actorEmail": null, "actorRole": null, "metadata": {"source": "%s", "channel": "%s"},
                 "createdAt": "2027-01-15T12:00:00Z"}
                """.formatted(log.get("id"), action, entryId, source, channel))));
        assertThat(page.toString()).doesNotContain(phone(1), email(1), "marie", token);
    }

    /** Seven patients who chose both channels, except the last one. */
    private void addOneOfEach() throws Exception {
        patients = 0;
        add("both-ok", "BOTH");
        set(add("sms-only-consent", "BOTH"), "email_consent_at = NULL");
        set(add("sms-stopped", "BOTH"), "sms_opted_out_at = created_at");
        set(add("email-unsubscribed", "BOTH"), "email_unsubscribed_at = created_at");
        set(add("no-consent", "BOTH"), "sms_consent_at = NULL, email_consent_at = NULL");
        set(add("opted-out", "BOTH"), "sms_opted_out_at = created_at, email_unsubscribed_at = created_at");
        set(add("wrong-channel", "SMS"), "sms_consent_at = NULL");
    }

    private static void assertOnlyConsentingChannelsNotified() {
        assertThat(RECIPIENTS).containsExactlyInAnyOrder(email(1), phone(1), phone(2), email(3), phone(4));
    }

    private void set(long id, String assignments) {
        jdbc.update("UPDATE waitlist_entries SET " + assignments + " WHERE id = ?", id);
    }

    private List<Long> idsIn(Session session) {
        return jdbc.queryForList("SELECT id FROM waitlist_entries WHERE clinic_id = ?", Long.class,
                session.clinicId());
    }

    /** With the contacts phone(1) and email(1), whatever the clinic. */
    private void addMarieTo(Session session, String channel) throws Exception {
        createdId(postAs(session.token(), session.path("/waitlist"), entry(session, "marie", channel, 1)));
    }

    /** The STOP reply of a patient, forwarded and signed by Twilio. */
    private void stop(String phone) throws Exception {
        reply(phone, "STOP");
    }

    private void reply(String phone, String keyword) throws Exception {
        String path = "/api/webhooks/twilio/sms";
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("From", phone).param("Body", keyword)
                .header("X-Twilio-Signature", TwilioSignatures.sign("twilio-secret", "http://localhost" + path,
                        Map.of("From", phone, "Body", keyword)))).andExpect(status().isOk());
    }

    /** The link in the emails that this clinic sends to a patient. */
    private void unsubscribeFrom(Session session, String patientName) throws Exception {
        String token = jdbc.queryForList("SELECT unsubscribe_token FROM waitlist_entries WHERE clinic_id = ? "
                + "AND patient_name = ? ORDER BY id", String.class, session.clinicId(), patientName).getFirst();
        postAs(null, "/api/public/unsubscribe/" + token, null).andExpect(status().isOk());
    }

    private static String phone(int patient) {
        return "+1514555010" + patient;
    }

    private static String email(int patient) {
        return "p" + patient + "@example.com";
    }

    private static String contact(Channel channel, int patient) {
        return channel == Channel.SMS ? phone(patient) : email(patient);
    }

    private static OfferNotification notification(Channel channel, Long entryId, String recipient) {
        boolean email = channel == Channel.EMAIL;
        return new OfferNotification(channel, recipient, "http://localhost:3000/claim/abc", "marie",
                "Clinique Rosemont", "Nettoyage", NOW.plusSeconds(3600), NOW.plusSeconds(1800), entryId,
                email ? "http://localhost:3000/unsubscribe/def" : null,
                email ? "http://localhost:8080/api/public/unsubscribe/def" : null);
    }

    /** The first patient added has the contacts phone(1) and email(1), and so on. */
    private long add(String name, String channel) throws Exception {
        patients++;
        return createdId(postAs(clinic.token(), clinic.path("/waitlist"), entry(clinic, name, channel, patients)));
    }

    private static String entry(Session session, String name, String channel, int patient) {
        return """
                {"serviceId": %d, "patientName": "%s", "patientEmail": "%s", "patientPhone": "%s",
                 "notifyChannel": "%s", "smsConsentAttested": true, "emailConsentAttested": true}
                """.formatted(session.serviceId(), name, email(patient), phone(patient), channel);
    }

    private long bookedSlot() throws Exception {
        return createdId(postAs(clinic.token(), clinic.path("/slots"),
                slotBody(clinic.serviceId(), "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));
    }

    private void cancel(long slot, int offers) throws Exception {
        postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.offersSent").value(offers));
    }
}
