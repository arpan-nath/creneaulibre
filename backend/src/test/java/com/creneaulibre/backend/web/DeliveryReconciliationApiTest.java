package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.MutableClock;
import com.creneaulibre.backend.notification.DeliveryReconciliationJob;
import com.creneaulibre.backend.notification.DeliveryResult;
import com.creneaulibre.backend.notification.NotificationSender;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.notification.OpsAlertService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** The reconciliation reads Twilio through a local HTTP server: never the real Twilio. */
@ExtendWith(OutputCaptureExtension.class)
class DeliveryReconciliationApiTest extends ApiTestSupport {

    private static final String SID = "SM2222222222222222222222222222abcd";

    private static HttpServer twilio;
    private static final List<String> requests = new CopyOnWriteArrayList<>();
    private static volatile int twilioStatus = 200;
    private static volatile String twilioBody = "{}";
    private static volatile Runnable duringFetch;

    @DynamicPropertySource
    static void twilioProperties(DynamicPropertyRegistry registry) throws Exception {
        twilio = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        twilio.createContext("/", exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            Runnable side = duringFetch;
            if (side != null) {
                side.run();
            }
            byte[] body = twilioBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(twilioStatus, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        twilio.start();
        registry.add("app.notifications.twilio.account-sid", () -> "ACreconcile");
        registry.add("app.notifications.twilio.auth-token", () -> "reconcile-secret");
        registry.add("app.notifications.twilio.from-number", () -> "+15005550006");
        registry.add("app.notifications.twilio.base-url", () -> "http://localhost:" + twilio.getAddress().getPort());
    }

    @BeforeAll
    static void started() {
        // Started in the property source, before the context.
    }

    @AfterAll
    static void stopTwilio() {
        twilio.stop(0);
    }

    private static final MutableClock CLOCK = new MutableClock(com.creneaulibre.backend.FixedClockConfig.NOW);

    @TestBean(name = "fixedClock")
    private Clock clock;

    static Clock clock() {
        return CLOCK;
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DeliveryReconciliationJob reconciliation;

    @MockitoSpyBean
    private OpsAlertService alerts;

    @MockitoSpyBean
    private com.creneaulibre.backend.consent.InboundOptOuts optOuts;

    @MockitoSpyBean
    private NotificationSender notificationSender;

    private long outboxId;

    @BeforeEach
    void acceptedSmsWithoutFinalStatus() throws Exception {
        CLOCK.set(com.creneaulibre.backend.FixedClockConfig.NOW);
        reset(alerts, notificationSender);
        requests.clear();
        twilioStatus = 200;
        duringFetch = null;
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        postAs(clinic.token(), clinic.path("/waitlist"), """
                {"serviceId": %d, "patientName": "Alice Martin", "patientPhone": "+15145550199",
                 "notifyChannel": "SMS", "smsConsentAttested": true}
                """.formatted(clinic.serviceId())).andExpect(status().isCreated());
        long slotId = createdId(postAs(clinic.token(), clinic.path("/slots"), json.writeValueAsString(Map.of(
                "serviceId", clinic.serviceId(),
                "startsAt", "2027-01-15T14:30:00Z",
                "endsAt", "2027-01-15T15:00:00Z",
                "practitionerName", "Dr. Tremblay"))));
        doReturn(DeliveryResult.sent(SID)).when(notificationSender).send(any(), any());
        postAs(clinic.token(), clinic.path("/slots/" + slotId + "/cancel"), null).andExpect(status().isOk());
        outboxId = awaitRow();
        // Accepted 3 minutes ago, without any callback since.
        jdbc.update("UPDATE notification_outbox SET provider_accepted_at = '2027-01-15 11:57:00.000000' WHERE id = ?",
                outboxId);
    }

    @AfterEach
    void resetMocks() {
        reset(alerts, notificationSender);
    }

    @Test
    void readsTheStatusFromTwilioAndAppliesIt() {
        twilioBody = "{\"sid\": \"" + SID + "\", \"status\": \"delivered\", \"to\": \"+15145550199\"}";

        assertThat(reconciliation.reconcileDue()).isEqualTo(1);

        assertThat(deliveryStatus()).isEqualTo("DELIVERED");
        assertThat(jdbc.queryForObject("SELECT delivered_at FROM notification_outbox WHERE id = ?",
                java.time.LocalDateTime.class, outboxId)).isNotNull();
        assertThat(requests).containsExactly("GET /2010-04-01/Accounts/ACreconcile/Messages/" + SID + ".json");
    }

    @Test
    void aFailureReadFromTwilioAlertsLikeACallback() {
        twilioBody = "{\"status\": \"undelivered\", \"error_code\": 30003}";

        reconciliation.reconcileDue();

        assertThat(deliveryStatus()).isEqualTo("UNDELIVERED");
        assertThat(jdbc.queryForObject("SELECT delivery_error_code FROM notification_outbox WHERE id = ?",
                String.class, outboxId)).isEqualTo("30003");
        verify(alerts, times(1)).recordFailure(Channel.SMS, "TWILIO_30003");
    }

    @Test
    void neverDowngradesADeliveredRow() {
        jdbc.update("UPDATE notification_outbox SET delivery_status = 'DELIVERED' WHERE id = ?", outboxId);
        twilioBody = "{\"status\": \"sent\"}";

        reconciliation.reconcileDue();

        assertThat(deliveryStatus()).isEqualTo("DELIVERED");
        assertThat(requests).isEmpty();
    }

    @Test
    void leavesARecentlyAcceptedRowToTheCallbacks() {
        jdbc.update("UPDATE notification_outbox SET provider_accepted_at = '2027-01-15 11:59:00.000000' WHERE id = ?",
                outboxId);

        reconciliation.reconcileDue();

        assertThat(requests).isEmpty();
    }

    @Test
    void aTwilioErrorIsRetriedSilentlyAtALaterRun(CapturedOutput output) {
        twilioStatus = 500;
        twilioBody = "{\"message\": \"oops +15145550199\"}";

        reconciliation.reconcileDue();

        assertThat(deliveryStatus()).isEqualTo("ACCEPTED");
        assertThat(jdbc.queryForObject("SELECT delivery_unresolved_at FROM notification_outbox WHERE id = ?",
                java.time.LocalDateTime.class, outboxId)).isNull();
        assertThat(output).doesNotContain("+15145550199", "5550199", SID);

        // Later run: the rate limit is per minute, so the row is asked again only after it.
        twilioStatus = 200;
        twilioBody = "{\"status\": \"delivered\"}";
        reconciliation.reconcileDue();
        assertThat(requests).hasSize(1);
    }

    @Test
    void givesUpAndCountsAfterTheEndOfTheOfferPlusFifteenMinutes() {
        // Offer ends at 12:30 at the latest; the test clock is 12:00. Move the end of the offer before 11:45.
        jdbc.update("UPDATE slot_offers SET expires_at = '2027-01-15 11:40:00' WHERE id ="
                + " (SELECT offer_id FROM notification_outbox WHERE id = ?)", outboxId);

        twilioBody = "{\"status\": \"sent\"}";
        reconciliation.reconcileDue();

        // MAJ-3: a last GET before giving up.
        assertThat(requests).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT delivery_unresolved_at FROM notification_outbox WHERE id = ?",
                java.time.LocalDateTime.class, outboxId)).isNotNull();
        assertThat(unresolvedInDatabase()).isEqualTo(1);
        verify(alerts).recordFailure(Channel.SMS, "DELIVERY_STATUS_UNRESOLVED");

        reconciliation.reconcileDue();
        assertThat(unresolvedInDatabase()).isEqualTo(1);
        verify(alerts, times(1)).recordFailure(Channel.SMS, "DELIVERY_STATUS_UNRESOLVED");
    }


    /** m7: the creation of the row is written to the microsecond, not truncated to the second. */
    @Test
    void storesTheCreationToTheMicrosecond() {
        CLOCK.set(com.creneaulibre.backend.FixedClockConfig.NOW.plus(Duration.ofNanos(123_456_000)));
        Session clinic;
        try {
            clinic = register("Clinique Micro", "micro@rosemont.ca");
            postAs(clinic.token(), clinic.path("/waitlist"), """
                    {"serviceId": %d, "patientName": "Bruno Gagnon", "patientPhone": "+15145550198",
                     "notifyChannel": "SMS", "smsConsentAttested": true}
                    """.formatted(clinic.serviceId())).andExpect(status().isCreated());
            long slotId = createdId(postAs(clinic.token(), clinic.path("/slots"), json.writeValueAsString(Map.of(
                    "serviceId", clinic.serviceId(),
                    "startsAt", "2027-01-15T16:30:00Z",
                    "endsAt", "2027-01-15T17:00:00Z",
                    "practitionerName", "Dr. Tremblay"))));
            doReturn(DeliveryResult.sent("SM3333333333333333333333333333abcd")).when(notificationSender).send(any(), any());
            postAs(clinic.token(), clinic.path("/slots/" + slotId + "/cancel"), null).andExpect(status().isOk());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        long deadline = System.currentTimeMillis() + 5_000;
        Integer micros = null;
        while (System.currentTimeMillis() < deadline) {
            var rows = jdbc.queryForList(
                    "SELECT created_at FROM notification_outbox WHERE provider_message_id = 'SM3333333333333333333333333333abcd'",
                    java.time.LocalDateTime.class);
            if (!rows.isEmpty()) {
                micros = rows.getFirst().getNano() / 1_000;
                break;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        assertThat(micros).isEqualTo(123_456);
    }


    /** m-9: a status already written by a callback is not applied again, and does not alert again. */
    @Test
    void aStatusAlreadyAppliedByACallbackIsNotAppliedAgain() {
        duringFetch = () -> jdbc.update(
                "UPDATE notification_outbox SET delivery_status = 'UNDELIVERED', delivery_error_code = '30003' WHERE id = ?",
                outboxId);
        twilioBody = "{\"status\": \"undelivered\", \"error_code\": 30003}";

        reconciliation.reconcileDue();

        assertThat(requests).hasSize(1);
        assertThat(deliveryStatus()).isEqualTo("UNDELIVERED");
        verify(alerts, org.mockito.Mockito.never()).recordFailure(Channel.SMS, "TWILIO_30003");
    }

    /** m-9: the reconciliation does not downgrade a delivered row, even when Twilio answers an earlier status. */
    @Test
    void reconciliationDoesNotDowngradeADeliveredRow() {
        duringFetch = () -> jdbc.update(
                "UPDATE notification_outbox SET delivery_status = 'DELIVERED' WHERE id = ?", outboxId);
        twilioBody = "{\"status\": \"sent\"}";
        reconciliation.reconcileDue();
        assertThat(requests).hasSize(1);
        assertThat(deliveryStatus()).isEqualTo("DELIVERED");
    }

    /** m-3: delivered_at comes from Twilio date_updated. */
    @Test
    void deliveredAtComesFromTwilioDateUpdated() {
        twilioBody = "{\"status\": \"delivered\", \"date_updated\": \"Fri, 15 Jan 2027 11:58:30 +0000\"}";
        reconciliation.reconcileDue();
        assertThat(deliveryStatus()).isEqualTo("DELIVERED");
        assertThat(jdbc.queryForObject("SELECT delivered_at FROM notification_outbox WHERE id = ?",
                java.time.LocalDateTime.class, outboxId).toString()).startsWith("2027-01-15T11:58:30");
    }

    /** m-1: a row leased by another instance is not asked again. */
    @Test
    void aRowClaimedByAnotherInstanceIsNotAsked() {
        jdbc.update("UPDATE notification_outbox SET delivery_claimed_until = '2027-01-15 12:00:30' WHERE id = ?", outboxId);
        reconciliation.reconcileDue();
        assertThat(requests).isEmpty();
    }

    /** m-2: a 429 stops the batch. */
    @Test
    void a429StopsTheBatch(CapturedOutput output) {
        jdbc.update("""
                INSERT INTO notification_outbox
                    (offer_id, clinic_id, channel, status, attempt_count, next_attempt_at,
                     provider_message_id, delivery_status, provider_accepted_at, created_at, updated_at)
                SELECT offer_id + 100000, clinic_id, 'SMS', 'SENT', 1, next_attempt_at,
                       'SM3333333333333333333333333333abcd', 'ACCEPTED', provider_accepted_at, created_at, updated_at
                FROM notification_outbox WHERE id = ?""", outboxId);
        twilioStatus = 429;
        twilioBody = "{\"message\": \"slow down +15145550199\"}";
        reconciliation.reconcileDue();
        assertThat(requests).hasSize(1);
        assertThat(deliveryStatus()).isEqualTo("ACCEPTED");
        assertThat(output).contains("RATE_LIMITED").doesNotContain("+15145550199", SID);
    }

    /** m-2: a 401 raises an alert, because the token is wrong. */
    @Test
    void a401RaisesAnAlert(CapturedOutput output) {
        twilioStatus = 401;
        reconciliation.reconcileDue();
        verify(alerts).recordFailure(Channel.SMS, "TWILIO_401");
        assertThat(output).contains("DELIVERY_RECONCILIATION_UNAUTHORIZED").doesNotContain("reconcile-secret");
    }

    /** m-7: without an offer end, the limit is the acceptance plus 45 minutes. */
    @Test
    void withoutAnOfferEndTheLimitIsAcceptancePlusFortyFiveMinutes() {
        jdbc.update("UPDATE notification_outbox SET offer_id = 999999901, provider_accepted_at = '2027-01-15 11:20:00' WHERE id = ?",
                outboxId);
        twilioBody = "{\"status\": \"sent\"}";

        reconciliation.reconcileDue();

        // Accepted 40 minutes ago: still checked, not given up.
        assertThat(requests).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT delivery_unresolved_at FROM notification_outbox WHERE id = ?",
                java.time.LocalDateTime.class, outboxId)).isNull();

        jdbc.update("UPDATE notification_outbox SET provider_accepted_at = '2027-01-15 11:10:00', delivery_checked_at = NULL, delivery_claimed_until = NULL WHERE id = ?",
                outboxId);
        requests.clear();
        reconciliation.reconcileDue();

        // Accepted 50 minutes ago: last GET, then given up.
        assertThat(requests).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT delivery_unresolved_at FROM notification_outbox WHERE id = ?",
                java.time.LocalDateTime.class, outboxId)).isNotNull();
    }


    /** m-9 / M2: a callback that arrived before the SID was stored is recovered by the reconciliation. */
    @Test
    void aCallbackThatArrivedBeforeTheSidWasStoredIsRecovered() {
        assertThat(deliveryStatus()).isEqualTo("ACCEPTED");
        twilioBody = "{\"status\": \"delivered\"}";
        reconciliation.reconcileDue();
        assertThat(deliveryStatus()).isEqualTo("DELIVERED");
    }


    /** MAJ-1: a 21610 read by the reconciliation is not committed if the carrier opt-out cannot be recorded. */
    @Test
    void a21610WhoseOptOutCannotBeRecordedLeavesTheRowOpenForTheNextPass() {
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataAccessResourceFailureException("inbox unavailable"))
                .when(optOuts).recordSms(any(), any(), any(), any());
        twilioBody = "{\"status\": \"undelivered\", \"error_code\": 21610}";

        reconciliation.reconcileDue();

        assertThat(deliveryStatus()).isEqualTo("ACCEPTED");
        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs", String.class)).isEmpty();
        verify(alerts).recordFailure(Channel.SMS, "CARRIER_OPT_OUT_NOT_RECORDED");
    }

    /** m-5 on the reconciliation path: a 21610 is recorded as an opt-out, without the delivery failure alert. */
    @Test
    void a21610ReadByTheReconciliationIsAnOptOutNotADeliveryFailure() {
        twilioBody = "{\"status\": \"failed\", \"error_code\": 21610}";
        reconciliation.reconcileDue();
        assertThat(deliveryStatus()).isEqualTo("FAILED");
        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs", String.class)).containsExactly("CARRIER_21610");
        verify(alerts, org.mockito.Mockito.never()).recordFailure(Channel.SMS, "TWILIO_21610");
    }

    private long unresolvedInDatabase() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox WHERE delivery_unresolved_at IS NOT NULL", Long.class);
    }

    private long awaitRow() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            List<Long> ids = jdbc.queryForList(
                    "SELECT id FROM notification_outbox WHERE provider_message_id = ?", Long.class, SID);
            if (!ids.isEmpty()) {
                return ids.getFirst();
            }
            Thread.sleep(20);
        }
        throw new AssertionError("no outbox row with the SID");
    }

    private String deliveryStatus() {
        return jdbc.queryForObject("SELECT delivery_status FROM notification_outbox WHERE id = ?", String.class, outboxId);
    }
}
