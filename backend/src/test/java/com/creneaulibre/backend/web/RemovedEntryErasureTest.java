package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.creneaulibre.backend.consent.ContactHashProperties;
import com.creneaulibre.backend.consent.ContactHasher;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.notification.ConsentGatedNotificationSender;
import com.creneaulibre.backend.notification.OfferNotification;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.notification.TwilioSignatures;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.service.WaitlistService;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

/**
 * Issue #27: a removed waitlist entry always erases its contact details, and opt-outs survive removal (including
 * STOP after removal, pending opt-outs racing with removal, and START lifting the SMS suppression).
 */
@TestPropertySource(properties = {
        "app.notifications.twilio.account-sid=AC123",
        "app.notifications.twilio.auth-token=twilio-secret",
        "app.notifications.twilio.from-number=+15005550006"})
class RemovedEntryErasureTest extends ApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private WaitlistEntryRepository entries;

    @Autowired
    private WaitlistService waitlist;

    @Autowired
    private ConsentGatedNotificationSender gate;

    @Autowired
    private ContactHasher hasher;

    @Autowired
    private ContactHashProperties hashProperties;

    @Autowired
    private com.creneaulibre.backend.consent.ContactOptOuts optOuts;

    @Autowired
    private com.creneaulibre.backend.consent.ContactSuppressions suppressions;

    private Session clinic;

    @BeforeEach
    void registerClinic() throws Exception {
        clinic = register("Clinique Rosemont", "admin@rosemont.ca");
    }

    @Test
    void removingAnEntryErasesItsContactDetails() throws Exception {
        long id = add(clinic, "Marie Tremblay", email(1), phone(1), "BOTH");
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
        mockMvc.perform(get("/api/public/unsubscribe/" + token)).andExpect(status().isNotFound());
    }

    @Test
    void aStopThenARemovalAlwaysErasesThePhoneAndKeepsTheNumberBlockedEverywhere() throws Exception {
        Session laurier = register("Clinique Laurier", "admin@laurier.ca");
        long id = add(clinic, "Marie", email(1), phone(1), "SMS");
        stop(phone(1));

        postAs(clinic.token(), clinic.path("/waitlist/" + id + "/cancel"), null).andExpect(status().isOk());

        assertThat(row(id).get("patient_name")).isEqualTo("");
        assertThat(row(id).get("patient_phone")).isNull();
        assertThat(row(id).get("patient_email")).isNull();

        long again = add(clinic, "Marie", email(1), phone(1), "SMS");
        long other = add(laurier, "Marie", email(1), phone(1), "SMS");
        assertThat(find(clinic, again).get("smsStatus").asText()).isEqualTo("UNAVAILABLE");
        assertThat(find(laurier, other).get("smsStatus").asText()).isEqualTo("UNAVAILABLE");
        assertThat(gate.send(smsNotification(again, phone(1)), Optional::empty).outcome().name()).isEqualTo("REFUSED");
        assertThat(gate.send(smsNotification(other, phone(1)), Optional::empty).outcome().name()).isEqualTo("REFUSED");
    }

    /** B1: a STOP that arrives after removal finds no waitlist entry, yet must still block future entries everywhere. */
    @Test
    void aStopAfterRemovalBlocksFutureEntriesEverywhere() throws Exception {
        Session laurier = register("Clinique Laurier", "admin@laurier.ca");
        long id = add(clinic, "Marie", email(1), phone(1), "SMS");
        postAs(clinic.token(), clinic.path("/waitlist/" + id + "/cancel"), null).andExpect(status().isOk());

        stop(phone(1));

        long againClinic = add(clinic, "Marie", email(1), phone(1), "SMS");
        long againOther = add(laurier, "Marie", email(1), phone(1), "SMS");
        assertThat(find(clinic, againClinic).get("smsStatus").asText()).isEqualTo("UNAVAILABLE");
        assertThat(find(laurier, againOther).get("smsStatus").asText()).isEqualTo("UNAVAILABLE");
        assertThat(gate.send(smsNotification(againClinic, phone(1)), Optional::empty).outcome().name())
                .isEqualTo("REFUSED");
        assertThat(gate.send(smsNotification(againOther, phone(1)), Optional::empty).outcome().name())
                .isEqualTo("REFUSED");
    }

    /** B2 (SMS): a STOP still pending in inbound_opt_outs when cancel runs must not be lost, including under a race. */
    @Test
    void aPendingStopRacingWithRemovalIsNeverLost() throws Exception {
        Session laurier = register("Clinique Laurier", "admin@laurier.ca");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 12; round++) {
                String p = "+151455502" + String.format("%02d", round);
                String e = "race-sms-" + round + "@example.com";
                long id = add(clinic, "Race " + round, e, p, "SMS");
                sendSmsWebhook(p, "STOP");

                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch go = new CountDownLatch(1);
                Future<?> cancelFuture = pool.submit(() -> {
                    ready.countDown();
                    await(go);
                    waitlist.cancel(clinic.clinicId(), id);
                });
                Future<?> applyFuture = pool.submit(() -> {
                    ready.countDown();
                    await(go);
                    applyOptOuts();
                });
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                go.countDown();
                cancelFuture.get(10, TimeUnit.SECONDS);
                applyFuture.get(10, TimeUnit.SECONDS);
                applyOptOuts();

                assertThat(row(id).get("patient_phone")).isNull();
                long reJoined = add(clinic, "Race " + round, e, p, "SMS");
                long inOther = add(laurier, "Race " + round, e, p, "SMS");
                assertThat(find(clinic, reJoined).get("smsStatus").asText())
                        .as("round %d same clinic", round).isEqualTo("UNAVAILABLE");
                assertThat(find(laurier, inOther).get("smsStatus").asText())
                        .as("round %d other clinic", round).isEqualTo("UNAVAILABLE");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** B2 (EMAIL): a pending unsubscribe racing with removal must still block the email in that clinic only. */
    @Test
    void aPendingEmailUnsubscribeRacingWithRemovalIsNeverLost() throws Exception {
        Session laurier = register("Clinique Laurier", "admin@laurier.ca");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 12; round++) {
                String p = "+151455503" + String.format("%02d", round);
                String e = "race-email-" + round + "@example.com";
                long id = add(clinic, "EmailRace " + round, e, p, "EMAIL");
                String unsubToken = token(id);
                postAs(null, "/api/public/unsubscribe/" + unsubToken, null).andExpect(status().isOk());

                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch go = new CountDownLatch(1);
                Future<?> cancelFuture = pool.submit(() -> {
                    ready.countDown();
                    await(go);
                    waitlist.cancel(clinic.clinicId(), id);
                });
                Future<?> applyFuture = pool.submit(() -> {
                    ready.countDown();
                    await(go);
                    applyOptOuts();
                });
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                go.countDown();
                cancelFuture.get(10, TimeUnit.SECONDS);
                applyFuture.get(10, TimeUnit.SECONDS);
                applyOptOuts();

                assertThat(row(id).get("patient_email")).isNull();
                long reJoined = add(clinic, "EmailRace " + round, e, p, "EMAIL");
                long inOther = add(laurier, "EmailRace " + round, e, p, "EMAIL");
                assertThat(find(clinic, reJoined).get("emailStatus").asText())
                        .as("round %d same clinic", round).isEqualTo("OPTED_OUT");
                assertThat(find(laurier, inOther).get("emailStatus").asText())
                        .as("round %d other clinic", round).isEqualTo("OK");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** M1: STOP -> removal (phone erased) -> START removes the SMS suppression and leaves no phone on the removed row. */
    @Test
    void stopThenRemovalThenStartLiftsSuppressionAndLeavesNoPhone() throws Exception {
        Session laurier = register("Clinique Laurier", "admin@laurier.ca");
        long id = add(clinic, "Marie", email(1), phone(1), "SMS");
        stop(phone(1));
        postAs(clinic.token(), clinic.path("/waitlist/" + id + "/cancel"), null).andExpect(status().isOk());
        assertThat(row(id).get("patient_phone")).isNull();

        sendSmsWebhook(phone(1), "START");
        applyRepliesOneMicrosecondApart();

        assertThat(row(id).get("patient_phone")).isNull();
        long again = add(clinic, "Marie", email(1), phone(1), "SMS");
        long other = add(laurier, "Marie", email(1), phone(1), "SMS");
        assertThat(find(clinic, again).get("smsStatus").asText()).isEqualTo("OK");
        assertThat(find(laurier, other).get("smsStatus").asText()).isEqualTo("OK");
    }

    @Test
    void normalizationMatchesPhoneFormatsAndEmailCase() throws Exception {
        long smsId = add(clinic, "Marie", email(1), "+15145550199", "SMS");
        stop("+15145550199");
        postAs(clinic.token(), clinic.path("/waitlist/" + smsId + "/cancel"), null).andExpect(status().isOk());

        for (String spelling : List.of("+1 514 555-0199", "514-555-0199", "5145550199", "(514) 555.0199")) {
            long reJoined = add(clinic, "Marie", email(2), spelling, "SMS");
            assertThat(find(clinic, reJoined).get("smsStatus").asText())
                    .as("spelling %s", spelling).isEqualTo("UNAVAILABLE");
        }

        long emailId = add(clinic, "Paul", "Paul.Tremblay@Example.COM", phone(2), "EMAIL");
        postAs(null, "/api/public/unsubscribe/" + token(emailId), null).andExpect(status().isOk());
        applyOptOuts();
        postAs(clinic.token(), clinic.path("/waitlist/" + emailId + "/cancel"), null).andExpect(status().isOk());

        for (String spelling : List.of("paul.tremblay@example.com", "  PAUL.TREMBLAY@example.com  ")) {
            long reJoined = add(clinic, "Paul", spelling, phone(3), "EMAIL");
            assertThat(find(clinic, reJoined).get("emailStatus").asText())
                    .as("email spelling %s", spelling).isEqualTo("OPTED_OUT");
        }
    }

    /** m2: findWaitingIds must never return a CANCELLED entry. */
    @Test
    void findWaitingIdsExcludesCancelledEntries() throws Exception {
        long waitingId = add(clinic, "Paul", email(2), phone(2), "SMS");
        long cancelledId = add(clinic, "Marie", email(1), phone(1), "SMS");
        postAs(clinic.token(), clinic.path("/waitlist/" + cancelledId + "/cancel"), null).andExpect(status().isOk());

        assertThat(entries.findWaitingIds(clinic.clinicId(), clinic.serviceId())).containsExactly(waitingId);
    }

    @Test
    void aRemovedEntryIsNotOfferedACancelledSlot() throws Exception {
        long id = add(clinic, "Marie", email(1), phone(1), "SMS");
        postAs(clinic.token(), clinic.path("/waitlist/" + id + "/cancel"), null).andExpect(status().isOk());
        long slot = createdId(postAs(clinic.token(), clinic.path("/slots"),
                slotBody(clinic.serviceId(), "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));

        postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM slot_offers WHERE waitlist_entry_id = ?",
                Integer.class, id)).isZero();
    }

    @Test
    void removingAnEntryWritesNoContactDetailInTheLogs() throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        long id = add(clinic, "Marie Tremblay", email(1), phone(1), "BOTH");
        String unsubToken = token(id);
        try {
            stop(phone(1));
            postAs(null, "/api/public/unsubscribe/" + unsubToken, null).andExpect(status().isOk());
            applyOptOuts();
            postAs(clinic.token(), clinic.path("/waitlist/" + id + "/cancel"), null).andExpect(status().isOk());
        } finally {
            root.detachAppender(appender);
        }
        List<String> logs = appender.list.stream()
                .map(e -> e.getFormattedMessage() + " " + e.getMDCPropertyMap()).toList();
        String phoneHash = hasher.hash(ContactChannel.SMS, phone(1));
        String emailHash = hasher.hash(ContactChannel.EMAIL, email(1));
        String key = hashProperties.key();
        assertThat(logs).noneMatch(line -> line.contains("Marie Tremblay") || line.contains(phone(1))
                || line.contains(email(1)) || line.contains(unsubToken)
                || line.contains(phoneHash) || line.contains(emailHash) || line.contains(key));
    }


    @Test
    void publicWaitlistJoinAlsoRespectsSuppressionsAfterRemoval() throws Exception {
        long id = add(clinic, "Marie", email(1), phone(1), "BOTH");
        stop(phone(1));
        postAs(null, "/api/public/unsubscribe/" + token(id), null).andExpect(status().isOk());
        applyOptOuts();
        postAs(clinic.token(), clinic.path("/waitlist/" + id + "/cancel"), null).andExpect(status().isOk());

        String slug = jdbc.queryForObject("SELECT slug FROM clinics WHERE id = ?", String.class, clinic.clinicId());
        long joinedId = read(postAs(null, "/api/public/clinics/" + slug + "/waitlist", """
                {"serviceId": %d, "patientName": "Marie", "patientEmail": "%s", "patientPhone": "%s",
                 "notifyChannel": "BOTH", "consent": true}
                """.formatted(clinic.serviceId(), email(1), phone(1))).andExpect(status().isCreated()))
                .get("id").asLong();

        JsonNode entry = find(clinic, joinedId);
        assertThat(entry.get("smsStatus").asText()).isEqualTo("UNAVAILABLE");
        assertThat(entry.get("emailStatus").asText()).isEqualTo("OPTED_OUT");
    }


    /** m-1: with no entry left, only the suppression itself tells that a late START is too old. */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(longs = {-1, 0})
    void anEarlierOrSimultaneousStartDoesNotLiftASuppressionRecordedAfterRemoval(long offsetMicros) throws Exception {
        long id = add(clinic, "Marie", email(1), phone(1), "SMS");
        postAs(clinic.token(), clinic.path("/waitlist/" + id + "/cancel"), null).andExpect(status().isOk());
        stop(phone(1));
        Instant suppressedAt = suppressions.findSmsCreatedAt(phone(1)).orElseThrow();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE patient_phone = ? "
                + "OR sms_opted_out_at IS NOT NULL", Integer.class, phone(1))).isZero();

        sendSmsWebhook(phone(1), "START");
        int updated = jdbc.update("UPDATE inbound_opt_outs SET received_at = ? WHERE type = 'START'",
                java.time.LocalDateTime.ofInstant(
                        suppressedAt.plus(offsetMicros, java.time.temporal.ChronoUnit.MICROS),
                        java.time.ZoneOffset.UTC));
        assertThat(updated).isEqualTo(1);
        applyOptOuts();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inbound_opt_outs", Integer.class)).isZero();
        assertThat(suppressions.findSmsCreatedAt(phone(1))).contains(suppressedAt);
        long again = add(clinic, "Marie", email(1), phone(1), "SMS");
        assertThat(find(clinic, again).get("smsStatus").asText()).isEqualTo("UNAVAILABLE");
        assertThat(gate.send(smsNotification(again, phone(1)), Optional::empty).outcome().name()).isEqualTo("REFUSED");
    }

    /** m-3: the entry itself is OK; only contact_suppressions blocks its contact. */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(ContactChannel.class)
    void aSuppressionAloneBlocksAnEntryThatIsOtherwiseOk(ContactChannel channel) throws Exception {
        Session laurier = register("Clinique Laurier", "admin@laurier.ca");
        long id = add(clinic, "Marie", email(1), phone(1), channel.name());
        boolean sms = channel == ContactChannel.SMS;
        String contact = sms ? phone(1) : email(1);
        assertThat(optOuts.isOptedOut(channel, clinic.clinicId(), contact)).isFalse();

        suppressions.record(channel, sms ? null : clinic.clinicId(), contact,
                sms ? "TWILIO_WEBHOOK" : "PUBLIC_UNSUBSCRIBE", Instant.parse("2027-01-15T12:00:00Z"));

        assertThat(entries.findById(id).orElseThrow().consentStatus(channel))
                .isEqualTo(com.creneaulibre.backend.domain.ChannelConsentStatus.OK);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE sms_opted_out_at IS NOT NULL "
                + "OR email_unsubscribed_at IS NOT NULL", Integer.class)).isZero();

        assertThat(optOuts.isOptedOut(channel, clinic.clinicId(), contact)).isTrue();
        assertThat(optOuts.isOptedOut(channel, laurier.clinicId(), contact)).isEqualTo(sms);

        OfferNotification notification = sms ? smsNotification(id, phone(1))
                : new OfferNotification(Channel.EMAIL, email(1), "http://localhost:3000/claim/abc", "Marie",
                        "Clinique Rosemont", "Nettoyage", Instant.parse("2027-01-15T14:30:00Z"),
                        Instant.parse("2027-01-15T14:00:00Z"), id,
                        "http://localhost:3000/unsubscribe/def",
                        "http://localhost:8080/api/public/unsubscribe/def");
        var result = gate.send(notification, Optional::empty);
        assertThat(result.outcome().name()).isEqualTo("REFUSED");
        assertThat(result.errorCode()).isEqualTo(sms ? "SMS_UNAVAILABLE" : "OPTED_OUT");

        jdbc.update("DELETE FROM contact_suppressions");
        assertThat(optOuts.isOptedOut(channel, clinic.clinicId(), contact)).isFalse();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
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

    private long add(Session session, String name, String email, String phone, String channel) throws Exception {
        return createdId(postAs(session.token(), session.path("/waitlist"), """
                {"serviceId": %d, "patientName": "%s", "patientEmail": "%s", "patientPhone": "%s",
                 "notifyChannel": "%s", "smsConsentAttested": true, "emailConsentAttested": true}
                """.formatted(session.serviceId(), name, email, phone, channel)));
    }

    private void stop(String phone) throws Exception {
        sendSmsWebhook(phone, "STOP");
        applyOptOuts();
    }

    private void sendSmsWebhook(String phone, String keyword) throws Exception {
        String path = "/api/webhooks/twilio/sms";
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("From", phone).param("Body", keyword)
                .header("X-Twilio-Signature", TwilioSignatures.sign("twilio-secret", "http://localhost" + path,
                        Map.of("From", phone, "Body", keyword)))).andExpect(status().isOk());
    }

    private static OfferNotification smsNotification(long entryId, String phone) {
        return new OfferNotification(Channel.SMS, phone, "http://localhost:3000/claim/abc", "Marie",
                "Clinique Rosemont", "Nettoyage", Instant.parse("2027-01-15T14:30:00Z"),
                Instant.parse("2027-01-15T14:00:00Z"), entryId, null, null);
    }

    private static String phone(int patient) {
        return "+1514555010" + patient;
    }

    private static String email(int patient) {
        return "p" + patient + "@example.com";
    }
}
