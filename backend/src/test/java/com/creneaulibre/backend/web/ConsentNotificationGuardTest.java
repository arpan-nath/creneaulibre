package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.notification.ConsentGatedNotificationSender;
import com.creneaulibre.backend.notification.OfferNotification;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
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
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.task.TaskExecutor;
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
    private ContactOptOuts optOuts;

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

        optOuts.optOut(ContactChannel.SMS, phone(1));
        optOuts.optOut(ContactChannel.EMAIL, email(1));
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

    /** Opt-outs are about a person, not about an entry: those of all the clinics count, however they were typed. */
    @ParameterizedTest
    @EnumSource(Channel.class)
    void theGateRefusesAContactOptedOutInAnotherEntry(Channel channel) throws Exception {
        long id = add("marie", "BOTH");
        clinic = register("Clinique Laurier", "admin@laurier.ca");
        long elsewhere = add("marie", "BOTH");
        jdbc.update("UPDATE waitlist_entries SET patient_phone = '(514) 555-0101', patient_email = 'P1@Example.COM', "
                + "sms_opted_out_at = created_at, email_unsubscribed_at = created_at WHERE id = ?", elsewhere);

        gate.send(notification(channel, id, contact(channel, 1)));

        assertThat(RECIPIENTS).isEmpty();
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

        cancel(bookedSlot(), 1);

        assertThat(RECIPIENTS).containsExactly(phone(1));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE sms_opted_out_at IS NOT NULL "
                + "AND email_unsubscribed_at IS NULL", Integer.class)).isEqualTo(2);
        clinic = other;
        cancel(bookedSlot(), 0);
        assertThat(RECIPIENTS).hasSize(1);
        assertThat(output).contains("21610").doesNotContain(phone(1), "unsubscribed recipient");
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
        return createdId(postAs(clinic.token(), clinic.path("/waitlist"), """
                {"serviceId": %d, "patientName": "%s", "patientEmail": "%s", "patientPhone": "%s",
                 "notifyChannel": "%s", "smsConsentAttested": true, "emailConsentAttested": true}
                """.formatted(clinic.serviceId(), name, email(patients), phone(patients), channel)));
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
