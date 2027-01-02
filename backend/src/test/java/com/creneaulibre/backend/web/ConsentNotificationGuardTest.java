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
import java.util.Optional;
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
    private static volatile int twilioErrorStatus;
    /** In the thread of the provider, which has received the SMS and not answered yet. */
    private static volatile Runnable duringTheSms;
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
                duringTheSms.run();
            }
            byte[] response = (error == null ? "{}" : error).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(error == null ? 201 : twilioErrorStatus, response.length);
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
        twilioErrorStatus = 400;
        duringTheSms = () -> { };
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

        gate.send(notification(channel, id, contact(channel, 1)), Optional::empty);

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
        gate.send(notification, Optional::empty);
        jdbc.update("UPDATE waitlist_entries SET " + prefix + "_consent_at = created_at, " + optOut + " = created_at");
        gate.send(notification, Optional::empty);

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

        gate.send(notification(channel, id, contact(channel, 1)), Optional::empty);

        assertThat(RECIPIENTS).isEmpty();
    }

    /** All the clinics share the phone number that receives the STOP; an unsubscribe link is about one clinic. */
    @Test
    void anOptOutInAnotherClinicOnlyBlocksTheSms() throws Exception {
        long id = add("marie", "BOTH");
        clinic = register("Clinique Laurier", "admin@laurier.ca");
        patients = 0;
        optOutWithAnotherSpelling(add("marie", "BOTH"));

        gate.send(notification(Channel.SMS, id, phone(1)), Optional::empty);
        assertThat(RECIPIENTS).isEmpty();

        gate.send(notification(Channel.EMAIL, id, email(1)), Optional::empty);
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
            gate.send(notification(Channel.EMAIL, id, email(1)), Optional::empty);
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
                gate.send(notification(Channel.SMS, id, phone(1)), Optional::empty);
            }
        }
        assertThat(RECIPIENTS).isEmpty();
    }

    /** Clinic B sees a neutral status, everywhere, but the patient receives nothing. */
    @Test
    void aStopInAnotherClinicIsAppliedWithoutBeingRevealed() throws Exception {
        Session rosemont = clinic;
        long first = add("marie", "SMS");
        gate.send(notification(Channel.SMS, first, phone(1)), Optional::empty);
        RECIPIENTS.clear();
        stop(phone(1));
        clinic = register("Clinique Laurier", "admin@laurier.ca");

        String created = postAs(clinic.token(), clinic.path("/waitlist"), entry(clinic, "marie", "SMS", 1))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.smsStatus").value("UNAVAILABLE"))
                .andReturn().getResponse().getContentAsString();
        assertThat(created).doesNotContain("OPTED_OUT");
        getAs(clinic.token(), clinic.path("/waitlist")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].smsStatus").value("UNAVAILABLE"));
        long slot = bookedSlot();
        getAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel-preview")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEligible").value(0));
        cancel(slot, 0);
        long id = idsIn(clinic).get(0);
        gate.send(notification(Channel.SMS, id, phone(1)), Optional::empty);

        assertThat(RECIPIENTS).isEmpty();

        // A repeated STOP does not reveal the opt-out to clinic B.
        stop(phone(1));
        getAs(clinic.token(), clinic.path("/waitlist")).andExpect(jsonPath("$[0].smsStatus").value("UNAVAILABLE"));
        getAs(rosemont.token(), rosemont.path("/waitlist")).andExpect(jsonPath("$[0].smsStatus").value("OPTED_OUT"));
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

        gate.send(notification(channel, id, contact), Optional::empty);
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

        gate.send(notification(channel, id, contact(channel, 2)), Optional::empty);
        gate.send(notification(channel, 999_999L, contact(channel, 1)), Optional::empty);
        gate.send(notification(channel, null, contact(channel, 1)), Optional::empty);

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
        applyOptOuts();

        assertThat(RECIPIENTS).containsExactly(phone(1));
        assertThat(jdbc.update("DELETE FROM audit_logs WHERE action = 'SLOT_CANCELLED'")).isEqualTo(1);
        assertOptOutAudit(jdbc, "WAITLIST_SMS_CARRIER_OPT_OUT_21610", "TWILIO_21610", "SMS",
                idsIn(clinic));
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

        gate.send(notification(Channel.SMS, id, phone(1)), Optional::empty);
        reply(phone(1), "STOP");
        reply(phone(1), "START");
        twilioError = "{\"code\": 21610}";
        cancel(slot, 1);
        applyOptOuts();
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


    // Neutral SMS status: only the clinic that sent the last SMS sees OPTED_OUT

    @ParameterizedTest
    @CsvSource({"STOP, SMS", "STOP, BOTH", "21610, SMS", "21610, BOTH"})
    void onlyTheClinicOfTheLastSmsSeesWhoOptedOut(String origin, String channelAtB) throws Exception {
        Session a = register("Clinique Alpha Secrete", "alpha@example.ca");
        Session b = register("Clinique Beta", "beta@example.ca");
        long aEntry = createdId(postAs(a.token(), a.path("/waitlist"), entry(a, "marie", "SMS", 1)));
        long bBefore = createdId(postAs(b.token(), b.path("/waitlist"), entry(b, "marie", channelAtB, 1)));

        // B sent an earlier SMS, then A sent the last one: A is the clinic of the STOP.
        gate.send(notification(Channel.SMS, bBefore, phone(1)), Optional::empty);
        if (origin.equals("21610")) {
            twilioError = "{\"code\": 21610}";
        }
        gate.send(notification(Channel.SMS, aEntry, phone(1)), Optional::empty);
        twilioError = null;
        if (origin.equals("STOP")) {
            stop(phone(1));
        }
        applyOptOuts();
        RECIPIENTS.clear();

        String date = "2027-01-03T04:05:06Z";
        jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = '2027-01-03 04:05:06' "
                + "WHERE sms_opted_out_at IS NOT NULL");

        getAs(a.token(), a.path("/waitlist")).andExpect(jsonPath("$[0].smsStatus").value("OPTED_OUT"));

        List<String> bodies = new ArrayList<>();
        bodies.add(postAs(b.token(), b.path("/waitlist"), entry(b, "marie", "SMS", 1))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.smsStatus").value("UNAVAILABLE"))
                .andReturn().getResponse().getContentAsString());
        String list = getAs(b.token(), b.path("/waitlist")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[*].smsStatus").value(org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.is("UNAVAILABLE"))))
                .andReturn().getResponse().getContentAsString();
        bodies.add(list);

        // A future entry of A keeps OPTED_OUT.
        postAs(a.token(), a.path("/waitlist"), entry(a, "marie", "SMS", 1))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.smsStatus").value("OPTED_OUT"));

        bodies.add(postAs(b.token(), b.path("/waitlist/" + bBefore + "/consent"),
                "{\"channel\":\"SMS\",\"consentAttested\":true}")
                .andExpect(error(409, "CHANNEL_UNAVAILABLE"))
                .andReturn().getResponse().getContentAsString());
        postAs(a.token(), a.path("/waitlist/" + aEntry + "/consent"),
                "{\"channel\":\"SMS\",\"consentAttested\":true}")
                .andExpect(error(409, "CHANNEL_OPTED_OUT"));

        clinic = b;
        long slot = bookedSlot();
        ResultActionsPreview preview = preview(b, slot);
        bodies.add(preview.body());
        if (channelAtB.equals("BOTH")) {
            assertThat(json.readTree(preview.body()).get("recipients")).singleElement()
                    .satisfies(r -> assertThat(r.get("channel").asText()).isEqualTo("EMAIL"));
        } else {
            assertThat(json.readTree(preview.body()).get("totalEligible").asInt()).isZero();
        }

        bodies.add(getAs(b.token(), "/api/v1/audit-logs").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE clinic_id = ? AND action IN "
                + "('WAITLIST_SMS_OPTED_OUT','WAITLIST_SMS_OPTED_IN','WAITLIST_SMS_CARRIER_OPT_OUT_21610')",
                Integer.class, b.clinicId())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE clinic_id = ? AND action IN "
                + "('WAITLIST_SMS_OPTED_OUT','WAITLIST_SMS_CARRIER_OPT_OUT_21610')",
                Integer.class, a.clinicId())).isEqualTo(1);

        for (long id : idsIn(b)) {
            gate.send(notification(Channel.SMS, id, phone(1)), Optional::empty);
        }
        postAs(b.token(), b.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk());
        if (channelAtB.equals("BOTH")) {
            assertThat(RECIPIENTS).containsExactly(email(1));
        } else {
            assertThat(RECIPIENTS).isEmpty();
        }
        assertThat(RECIPIENTS).doesNotContain(phone(1));

        // Issue #27: cancelling an entry always erases its phone (even after an opt-out), so smsStatus is NOT_PROVIDED.
        bodies.add(postAs(b.token(), b.path("/waitlist/" + bBefore + "/cancel"), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.smsStatus").value("NOT_PROVIDED"))
                .andExpect(jsonPath("$.patientPhone").isEmpty())
                .andReturn().getResponse().getContentAsString());
        bodies.add(getAs(b.token(), b.path("/slots/" + slot)).andReturn().getResponse().getContentAsString());

        for (String body : bodies) {
            assertThat(body).doesNotContain("Clinique Alpha Secrete", date, "2027-01-03", "smsOptedOut",
                    "sms_opted_out", "OPTED_OUT", "CHANNEL_OPTED_OUT");
            assertNoOtherClinic(json.readTree(body), b.clinicId());
        }

        RECIPIENTS.clear();
        reply(phone(1), "START");
        getAs(a.token(), a.path("/waitlist")).andExpect(jsonPath("$[0].smsStatus").value("OK"))
                .andExpect(jsonPath("$[1].smsStatus").value("OK"));
        // bBefore ($[0]) was cancelled and erased (NOT_PROVIDED); only bAfter ($[1]) becomes OK and can receive SMS.
        getAs(b.token(), b.path("/waitlist")).andExpect(jsonPath("$[0].smsStatus").value("NOT_PROVIDED"))
                .andExpect(jsonPath("$[1].smsStatus").value("OK"));
        for (long id : idsIn(b)) {
            gate.send(notification(Channel.SMS, id, phone(1)), Optional::empty);
        }
        assertThat(RECIPIENTS).containsExactly(phone(1));
    }

    @Test
    void anOptOutWithoutAKnownLastSmsIsUnavailableInEveryClinic() throws Exception {
        Session a = clinic;
        Session b = register("Clinique Beta", "beta@example.ca");
        long aEntry = add("marie", "EMAIL");
        long bEntry = createdId(postAs(b.token(), b.path("/waitlist"), entry(b, "marie", "SMS", 1)));
        // An email says nothing about which SMS the patient replied to.
        gate.send(notification(Channel.EMAIL, aEntry, email(1)), Optional::empty);
        RECIPIENTS.clear();

        stop(phone(1));
        for (Session session : List.of(a, b)) {
            getAs(session.token(), session.path("/waitlist"))
                    .andExpect(jsonPath("$[0].smsStatus").value("UNAVAILABLE"));
        }
        gate.send(notification(Channel.SMS, bEntry, phone(1)), Optional::empty);
        assertThat(RECIPIENTS).isEmpty();

        // A repeated STOP does not make any clinic the one that received the first one.
        stop(phone(1));
        getAs(b.token(), b.path("/waitlist")).andExpect(jsonPath("$[0].smsStatus").value("UNAVAILABLE"));

        reply(phone(1), "UNSTOP");
        getAs(a.token(), a.path("/waitlist")).andExpect(jsonPath("$[0].smsStatus").value("OK"));
        getAs(b.token(), b.path("/waitlist")).andExpect(jsonPath("$[0].smsStatus").value("OK"));

        // After START, the next STOP is attributed to the clinic of the next last SMS.
        gate.send(notification(Channel.SMS, bEntry, phone(1)), Optional::empty);
        stop(phone(1));
        getAs(b.token(), b.path("/waitlist")).andExpect(jsonPath("$[0].smsStatus").value("OPTED_OUT"));
        getAs(a.token(), a.path("/waitlist")).andExpect(jsonPath("$[0].smsStatus").value("UNAVAILABLE"));
    }

    /** Beta sent the last SMS that the patient received: the STOP answers it, not the one that Alpha failed to send. */
    @ParameterizedTest
    @CsvSource({"400, 21211", "401, 20003", "429, 20429"})
    void aStopIsNotAttributedToAClinicWhoseSmsFailed(int status, int code) throws Exception {
        TwoClinics clinics = twoClinicsOfMarie();
        gate.send(notification(Channel.SMS, clinics.betaEntry(), phone(1)), Optional::empty);
        smsFails(status, code);
        gate.send(notification(Channel.SMS, clinics.alphaEntry(), phone(1)), Optional::empty);

        stop(phone(1));

        assertSmsStatuses(clinics, "UNAVAILABLE", "OPTED_OUT");
    }

    /** The SMS of Alpha may have been delivered: it is the most likely origin of the STOP. */
    @Test
    void aStopIsAttributedToTheClinicWhoseSmsMayHaveBeenDelivered() throws Exception {
        TwoClinics clinics = twoClinicsOfMarie();
        gate.send(notification(Channel.SMS, clinics.betaEntry(), phone(1)), Optional::empty);
        smsFails(500, 20500);
        gate.send(notification(Channel.SMS, clinics.alphaEntry(), phone(1)), Optional::empty);

        stop(phone(1));

        assertSmsStatuses(clinics, "OPTED_OUT", "UNAVAILABLE");
    }

    /** A failed attempt does not erase the earlier SMS that the same patient did receive. */
    @Test
    void aFailedSmsLeavesTheEarlierOneOfTheSameClinic() throws Exception {
        TwoClinics clinics = twoClinicsOfMarie();
        gate.send(notification(Channel.SMS, clinics.betaEntry(), phone(1)), Optional::empty);
        gate.send(notification(Channel.SMS, clinics.alphaEntry(), phone(1)), Optional::empty);
        smsFails(429, 20429);
        for (int attempt = 0; attempt < 3; attempt++) {
            gate.send(notification(Channel.SMS, clinics.alphaEntry(), phone(1)), Optional::empty);
        }

        stop(phone(1));

        assertSmsStatuses(clinics, "OPTED_OUT", "UNAVAILABLE");
    }

    /** The SMS arrives, and the patient replies, before Twilio has even answered the application. */
    @Test
    void aStopReceivedDuringTheCallIsAttributedToItsClinic() throws Exception {
        TwoClinics clinics = twoClinicsOfMarie();
        gate.send(notification(Channel.SMS, clinics.betaEntry(), phone(1)), Optional::empty);
        List<Exception> errors = new CopyOnWriteArrayList<>();
        // A request of its own, as in production: it is answered during the call, and applied once the call is over.
        Thread patient = new Thread(() -> {
            try {
                stop(phone(1));
            } catch (Exception e) {
                errors.add(e);
            }
        });
        duringTheSms = patient::start;
        gate.send(notification(Channel.SMS, clinics.alphaEntry(), phone(1)), Optional::empty);
        patient.join(20_000);

        assertThat(patient.isAlive()).isFalse();
        assertThat(errors).isEmpty();
        applyOptOuts();
        assertSmsStatuses(clinics, "OPTED_OUT", "UNAVAILABLE");
    }

    private record TwoClinics(Session alpha, long alphaEntry, Session beta, long betaEntry) {
    }

    private TwoClinics twoClinicsOfMarie() throws Exception {
        Session alpha = register("Clinique Alpha", "alpha@example.ca");
        Session beta = register("Clinique Beta", "beta@example.ca");
        return new TwoClinics(
                alpha, createdId(postAs(alpha.token(), alpha.path("/waitlist"), entry(alpha, "marie", "SMS", 1))),
                beta, createdId(postAs(beta.token(), beta.path("/waitlist"), entry(beta, "marie", "SMS", 1))));
    }

    private static void smsFails(int status, int code) {
        twilioErrorStatus = status;
        twilioError = "{\"code\": " + code + "}";
    }

    private void assertSmsStatuses(TwoClinics clinics, String alpha, String beta) throws Exception {
        getAs(clinics.alpha().token(), clinics.alpha().path("/waitlist")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].smsStatus").value(alpha));
        getAs(clinics.beta().token(), clinics.beta().path("/waitlist")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].smsStatus").value(beta));
    }

    private record ResultActionsPreview(String body) {
    }

    private ResultActionsPreview preview(Session session, long slot) throws Exception {
        return new ResultActionsPreview(getAs(session.token(), session.path("/slots/" + slot + "/cancel-preview"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    /** The only clinic that a response may name by its identifier is the one that reads it. */
    private static void assertNoOtherClinic(JsonNode node, long ownClinic) {
        if (node.isObject()) {
            node.fields().forEachRemaining(field -> {
                String name = field.getKey().toLowerCase(java.util.Locale.ROOT);
                if (name.contains("clinic")) {
                    assertThat(name).isEqualTo("clinicid");
                    assertThat(field.getValue().asLong()).isEqualTo(ownClinic);
                }
                assertThat(name).doesNotContain("optedout", "optout");
                assertNoOtherClinic(field.getValue(), ownClinic);
            });
        } else if (node.isArray()) {
            node.forEach(child -> assertNoOtherClinic(child, ownClinic));
        }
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
        applyRepliesOneMicrosecondApart();
    }

    /** The link in the emails that this clinic sends to a patient. */
    private void unsubscribeFrom(Session session, String patientName) throws Exception {
        String token = jdbc.queryForList("SELECT unsubscribe_token FROM waitlist_entries WHERE clinic_id = ? "
                + "AND patient_name = ? ORDER BY id", String.class, session.clinicId(), patientName).getFirst();
        postAs(null, "/api/public/unsubscribe/" + token, null).andExpect(status().isOk());
        applyOptOuts();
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
