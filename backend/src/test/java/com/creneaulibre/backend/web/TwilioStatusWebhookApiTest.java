package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.notification.DeliveryResult;
import com.creneaulibre.backend.notification.NotificationOutbox;
import com.creneaulibre.backend.notification.NotificationSender;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.notification.OpsAlertService;
import com.creneaulibre.backend.notification.TwilioSignatures;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.consent.OptOutNotRecordedException;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {
        "app.notifications.twilio.auth-token=" + TwilioStatusWebhookApiTest.TOKEN,
        "app.notifications.twilio.webhook-url=https://api.example.test/api/webhooks/twilio/sms",
        "app.api-public-base-url=https://api.example.test"
})
class TwilioStatusWebhookApiTest extends ApiTestSupport {

    static final String TOKEN = "twilio-status-secret";
    private static final String PATH = "/api/webhooks/twilio/status";
    private static final String SID = "SM11112222333344445555666677778888";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private com.creneaulibre.backend.notification.TwilioDeliveryStatusService statusService;

    @Autowired
    private com.creneaulibre.backend.notification.OptOutInboxJob optOutInbox;

    @MockitoSpyBean
    private OpsAlertService alerts;

    @MockitoSpyBean
    private NotificationOutbox outbox;

    @MockitoSpyBean
    private NotificationSender notificationSender;

    @MockitoSpyBean
    private InboundOptOuts optOuts;

    private long outboxId;

    @BeforeEach
    void setupOutboxRow() throws Exception {
        reset(alerts, outbox, notificationSender);
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        addSmsPatient(clinic, "Alice Martin", "+15145550199");
        long slotId = bookedSlot(clinic);
        doReturn(DeliveryResult.sent(SID)).when(notificationSender).send(any(), any());
        postAs(clinic.token(), clinic.path("/slots/" + slotId + "/cancel"), null)
                .andExpect(status().isOk());
        long deadline = System.currentTimeMillis() + 5_000;
        Long found = null;
        while (found == null && System.currentTimeMillis() < deadline) {
            List<Long> ids = jdbc.queryForList(
                    "SELECT id FROM notification_outbox WHERE provider_message_id = ?", Long.class, SID);
            if (!ids.isEmpty()) {
                found = ids.getFirst();
            } else {
                Thread.sleep(20);
            }
        }
        assertThat(found).as("outbox row with provider_message_id=%s", SID).isNotNull();
        outboxId = found;
    }

    @AfterEach
    void tearDown() {
        reset(alerts, outbox, notificationSender);
    }

    @Test
    void rejectsMissingOrInvalidSignatureWith403() throws Exception {
        mockMvc.perform(unsigned(Map.of("MessageSid", SID, "MessageStatus", "delivered")))
                .andExpect(error(403, "INVALID_SIGNATURE"));

        mockMvc.perform(unsigned(Map.of("MessageSid", SID, "MessageStatus", "delivered"))
                        .header("X-Twilio-Signature", "invalid-signature"))
                .andExpect(error(403, "INVALID_SIGNATURE"));

        assertThat(deliveryStatus()).isEqualTo("ACCEPTED");
    }

    @Test
    void verifiesProxiedRequestAgainstApiPublicBaseUrlNotSmsWebhookUrl() throws Exception {
        Map<String, String> params = Map.of("MessageSid", SID, "MessageStatus", "delivered");
        String signature = TwilioSignatures.sign(TOKEN, "https://api.example.test" + PATH, params);

        mockMvc.perform(unsigned(params)
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Twilio-Signature", signature))
                .andExpect(status().isOk());

        assertThat(deliveryStatus()).isEqualTo("DELIVERED");
    }

    @Test
    void advancesMonotonicallyAndIgnoresOutOfOrderAndDuplicateCallbacks() throws Exception {
        // Out-of-order: DELIVERED arrives directly after ACCEPTED (skipping SENT)
        callback(Map.of("MessageSid", SID, "MessageStatus", "delivered"))
                .andExpect(status().isOk());
        assertThat(deliveryStatus()).isEqualTo("DELIVERED");
        LocalDateTime firstDeliveredAt = deliveredAt();
        assertThat(firstDeliveredAt).isNotNull();

        // Late "sent" callback must NOT downgrade DELIVERED
        callback(Map.of("MessageSid", SID, "MessageStatus", "sent"))
                .andExpect(status().isOk());
        assertThat(deliveryStatus()).isEqualTo("DELIVERED");
        assertThat(deliveredAt()).isEqualTo(firstDeliveredAt);

        // Late "queued" / "accepted" must NOT downgrade DELIVERED
        callback(Map.of("MessageSid", SID, "MessageStatus", "queued"))
                .andExpect(status().isOk());
        assertThat(deliveryStatus()).isEqualTo("DELIVERED");

        // Late "failed" / "undelivered" must NOT downgrade DELIVERED nor alert
        callback(Map.of("MessageSid", SID, "MessageStatus", "undelivered", "ErrorCode", "30003"))
                .andExpect(status().isOk());
        assertThat(deliveryStatus()).isEqualTo("DELIVERED");
        assertThat(deliveryErrorCode()).isNull();
        verifyNoInteractions(alerts);

        // Duplicate DELIVERED is a no-op
        callback(Map.of("MessageSid", SID, "MessageStatus", "delivered"))
                .andExpect(status().isOk());
        assertThat(deliveryStatus()).isEqualTo("DELIVERED");
        assertThat(deliveredAt()).isEqualTo(firstDeliveredAt);
    }

    @Test
    void normalOrderAcceptedToSentToDelivered() throws Exception {
        assertThat(deliveryStatus()).isEqualTo("ACCEPTED");
        assertThat(jdbc.queryForObject(
                "SELECT provider_accepted_at FROM notification_outbox WHERE id = ?", Timestamp.class, outboxId))
                .isNotNull();

        callback(Map.of("MessageSid", SID, "MessageStatus", "sent"))
                .andExpect(status().isOk());
        assertThat(deliveryStatus()).isEqualTo("SENT");
        assertThat(deliveredAt()).isNull();

        callback(Map.of("MessageSid", SID, "MessageStatus", "delivered"))
                .andExpect(status().isOk());
        assertThat(deliveryStatus()).isEqualTo("DELIVERED");
        assertThat(deliveredAt()).isNotNull();
    }

    @Test
    void undeliveredAndFailedRecordErrorCodeAndAlertOnce(CapturedOutput output) throws Exception {
        callback(Map.of(
                "MessageSid", SID,
                "MessageStatus", "undelivered",
                "ErrorCode", "30003",
                "To", "+15145550199",
                "Body", "Secret patient message"))
                .andExpect(status().isOk());

        assertThat(deliveryStatus()).isEqualTo("UNDELIVERED");
        assertThat(deliveryErrorCode()).isEqualTo("30003");
        verify(alerts, times(1)).recordFailure(Channel.SMS, "TWILIO_30003");
        assertThat(output).contains("NOTIFICATION_DELIVERY_FAILED")
                .doesNotContain("+15145550199", "5550199", "Secret patient message");

        // Duplicate UNDELIVERED must NOT alert a second time
        callback(Map.of("MessageSid", SID, "MessageStatus", "undelivered", "ErrorCode", "30003"))
                .andExpect(status().isOk());
        verify(alerts, times(1)).recordFailure(Channel.SMS, "TWILIO_30003");

        // Late SENT must NOT downgrade UNDELIVERED
        callback(Map.of("MessageSid", SID, "MessageStatus", "sent"))
                .andExpect(status().isOk());
        assertThat(deliveryStatus()).isEqualTo("UNDELIVERED");
    }

    @Test
    void unknownSidReturns200WithNoPiiLogged(CapturedOutput output) throws Exception {
        callback(Map.of(
                "MessageSid", "SM99999999999999999999999999999999",
                "MessageStatus", "delivered",
                "To", "+15145550199",
                "From", "+15005550006"))
                .andExpect(status().isOk());

        assertThat(output).doesNotContain("+15145550199", "5550199", "SM99999999999999999999999999999999");
        verifyNoInteractions(alerts);
    }

    @Test
    void busyDatabaseReturns503ServiceBusyWithRetryAfter() throws Exception {
        doThrow(new DataAccessResourceFailureException("Pool exhausted"))
                .when(outbox).recordDeliveryStatus(any(), any(), any(), any(), any());

        callback(Map.of("MessageSid", SID, "MessageStatus", "delivered"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "2"))
                .andExpect(jsonPath("$.code").value("SERVICE_BUSY"));
    }

    @Test
    void phoneNumberInErrorCodeIsRejectedAndNotStored() throws Exception {
        callback(Map.of("MessageSid", SID, "MessageStatus", "failed", "ErrorCode", "5145550199"))
                .andExpect(status().isOk());

        assertThat(deliveryStatus()).isEqualTo("FAILED");
        assertThat(deliveryErrorCode()).isNull();
        verify(alerts, times(1)).recordFailure(Channel.SMS, "TWILIO_FAILED");
    }

    /** An unknown SID still gets 200, and is counted; the log, sampled, names neither the SID nor a number. */
    @Test
    void unknownSidIsCounted(CapturedOutput output) throws Exception {
        long before = statusService.unknownSidCount();
        callback(Map.of("MessageSid", "SM99999999999999999999999999999999", "MessageStatus", "delivered"))
                .andExpect(status().isOk());
        assertThat(statusService.unknownSidCount()).isEqualTo(before + 1);

        // A known SID, even a duplicate, is not counted.
        callback(Map.of("MessageSid", SID, "MessageStatus", "delivered")).andExpect(status().isOk());
        callback(Map.of("MessageSid", SID, "MessageStatus", "delivered")).andExpect(status().isOk());
        assertThat(statusService.unknownSidCount()).isEqualTo(before + 1);
        assertThat(output).doesNotContain("SM99999999999999999999999999999999");
    }

    /** m1: a row that is no longer SENT (cancelled) is never updated by a callback. */
    @Test
    void aCancelledRowIsNeverUpdatedByACallback() throws Exception {
        jdbc.update("UPDATE notification_outbox SET status = 'CANCELLED' WHERE id = ?", outboxId);

        callback(Map.of("MessageSid", SID, "MessageStatus", "delivered")).andExpect(status().isOk());
        callback(Map.of("MessageSid", SID, "MessageStatus", "undelivered", "ErrorCode", "30003"))
                .andExpect(status().isOk());

        assertThat(deliveryStatus()).isEqualTo("ACCEPTED");
        assertThat(deliveredAt()).isNull();
        assertThat(deliveryErrorCode()).isNull();
        verifyNoInteractions(alerts);
    }

    /** m6: a 21610 reported by a delivery status is recorded in the inbox, as when Twilio refuses the sending. */
    @Test
    void a21610ReportedByACallbackRecordsTheCarrierOptOut(CapturedOutput output) throws Exception {
        callback(Map.of("MessageSid", SID, "MessageStatus", "undelivered", "ErrorCode", "21610",
                "To", "+15145550199")).andExpect(status().isOk());

        assertThat(deliveryStatus()).isEqualTo("UNDELIVERED");
        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs", String.class)).containsExactly("CARRIER_21610");
        optOutInbox.applyDue();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM waitlist_entries WHERE patient_name = 'Alice Martin' AND sms_opted_out_at IS NOT NULL",
                Integer.class)).isEqualTo(1);
        assertThat(output).doesNotContain("+15145550199", "5550199");
    }

    /** m2: a parameter repeated with the same value is part of the signature, twice. */
    @Test
    void acceptsASignatureOverIdenticalRepeatedValues() throws Exception {
        StringBuilder signed = new StringBuilder("http://localhost" + PATH)
                .append("Extra").append("a").append("Extra").append("a")
                .append("MessageSid").append(SID).append("MessageStatus").append("delivered");
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA1");
        mac.init(new javax.crypto.spec.SecretKeySpec(TOKEN.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA1"));
        String signature = java.util.Base64.getEncoder()
                .encodeToString(mac.doFinal(signed.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("MessageSid", SID).param("MessageStatus", "delivered").param("Extra", "a", "a")
                        .header("X-Twilio-Signature", signature))
                .andExpect(status().isOk());
        assertThat(deliveryStatus()).isEqualTo("DELIVERED");
    }


    /** MAJ-1: if the carrier opt-out cannot be recorded, the terminal status is not committed, and Twilio gets a 5xx. */
    @Test
    void a21610WhoseOptOutCannotBeRecordedDoesNotCommitTheTerminalStatus(CapturedOutput output) throws Exception {
        doThrow(new DataAccessResourceFailureException("inbox unavailable"))
                .when(optOuts).recordSms(any(), any(), any(), any());

        callback(Map.of("MessageSid", SID, "MessageStatus", "undelivered", "ErrorCode", "21610"))
                .andExpect(status().isServiceUnavailable());

        assertThat(deliveryStatus()).isEqualTo("ACCEPTED");
        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs", String.class)).isEmpty();
        verify(alerts).recordFailure(Channel.SMS, "CARRIER_OPT_OUT_NOT_RECORDED");
        assertThat(output).contains("CARRIER_OPT_OUT_NOT_RECORDED");
    }

    /** m-5: a 21610 is an opt-out, not a delivery failure. The clinic still sees FAILED, without the failure alert. */
    @Test
    void a21610IsNotAlertedAsADeliveryFailure() throws Exception {
        callback(Map.of("MessageSid", SID, "MessageStatus", "undelivered", "ErrorCode", "21610"))
                .andExpect(status().isOk());

        assertThat(deliveryStatus()).isEqualTo("UNDELIVERED");
        verify(alerts, org.mockito.Mockito.never()).recordFailure(Channel.SMS, "TWILIO_21610");
        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs", String.class)).containsExactly("CARRIER_21610");
    }

    /** A 21610 replayed after a success adds no second opt-out, even after the first one was applied and deleted. */
    @Test
    void a21610ReplayedAfterSuccessRecordsTheCarrierOptOutOnlyOnce() throws Exception {
        Map<String, String> event = Map.of("MessageSid", SID, "MessageStatus", "undelivered", "ErrorCode", "21610");

        doThrow(new DataAccessResourceFailureException("inbox unavailable"))
                .when(optOuts).recordSms(any(), any(), any(), any());
        callback(event).andExpect(status().isServiceUnavailable());
        assertThat(deliveryStatus()).isEqualTo("ACCEPTED");
        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs", String.class)).isEmpty();

        reset(optOuts);
        callback(event).andExpect(status().isOk());
        assertThat(deliveryStatus()).isEqualTo("UNDELIVERED");
        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs", String.class)).containsExactly("CARRIER_21610");

        callback(event).andExpect(status().isOk());
        recorderForReplay.record(SID, com.creneaulibre.backend.notification.DeliveryStatus.FAILED, "21610");
        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs", String.class)).containsExactly("CARRIER_21610");

        optOutInbox.applyDue();
        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs", String.class)).isEmpty();
        callback(event).andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs", String.class)).isEmpty();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM waitlist_entries WHERE patient_name = 'Alice Martin' AND sms_opted_out_at IS NOT NULL",
                Integer.class)).isEqualTo(1);
    }

    @Autowired
    private com.creneaulibre.backend.notification.TwilioDeliveryRecorder recorderForReplay;

    /** m-6: the whole treatment of a 21610 callback stays under 10 seconds. */
    @Test
    void a21610CallbackIsTreatedInUnderTenSeconds() throws Exception {
        long start = System.nanoTime();
        callback(Map.of("MessageSid", SID, "MessageStatus", "failed", "ErrorCode", "21610"))
                .andExpect(status().isOk());
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - start)).isLessThan(java.time.Duration.ofSeconds(10));
        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs", String.class)).containsExactly("CARRIER_21610");
    }

    private ResultActions callback(Map<String, String> params) throws Exception {
        String signature = TwilioSignatures.sign(TOKEN, "http://localhost" + PATH, params);
        return mockMvc.perform(unsigned(params).header("X-Twilio-Signature", signature));
    }

    private static MockHttpServletRequestBuilder unsigned(Map<String, String> params) {
        MockHttpServletRequestBuilder builder = post(PATH).contentType(MediaType.APPLICATION_FORM_URLENCODED);
        params.forEach(builder::param);
        return builder;
    }

    private static Map<String, List<String>> toMulti(Map<String, String> params) {
        Map<String, List<String>> multi = new LinkedHashMap<>();
        params.forEach((k, v) -> multi.put(k, List.of(v)));
        return multi;
    }

    private String deliveryStatus() {
        return jdbc.queryForObject("SELECT delivery_status FROM notification_outbox WHERE id = ?", String.class, outboxId);
    }

    private String deliveryErrorCode() {
        return jdbc.queryForObject("SELECT delivery_error_code FROM notification_outbox WHERE id = ?", String.class, outboxId);
    }

    private LocalDateTime deliveredAt() {
        return jdbc.queryForObject("SELECT delivered_at FROM notification_outbox WHERE id = ?", LocalDateTime.class, outboxId);
    }

    private void addSmsPatient(Session clinic, String name, String phone) throws Exception {
        postAs(clinic.token(), clinic.path("/waitlist"), json.writeValueAsString(Map.of(
                "serviceId", clinic.serviceId(),
                "patientName", name,
                "patientPhone", phone,
                "notifyChannel", "SMS",
                "smsConsentAttested", true)))
                .andExpect(status().isCreated());
    }

    private long bookedSlot(Session clinic) throws Exception {
        return createdId(postAs(clinic.token(), clinic.path("/slots"), json.writeValueAsString(Map.of(
                "serviceId", clinic.serviceId(),
                "startsAt", "2027-01-15T14:30:00Z",
                "endsAt", "2027-01-15T15:00:00Z",
                "practitionerName", "Dr. Tremblay"))));
    }
}
