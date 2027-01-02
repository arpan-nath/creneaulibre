
package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.notification.DeliveryResult;
import com.creneaulibre.backend.notification.NotificationRetryJob;
import com.creneaulibre.backend.notification.NotificationSender;
import com.creneaulibre.backend.notification.OptOutInboxJob;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * MAJ-2: a slow Twilio answer on the reconciliation does not hold the shared scheduler. The context is closed after
 * this class: its schedulers deliver pending messages and apply opt-outs, which would change the data of later tests.
 */
@IntegrationTest
@org.springframework.test.annotation.DirtiesContext(
        classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class DeliveryReconciliationIsolationTest extends ApiTestSupport {

    private static final String SID = "SM4444444444444444444444444444abcd";
    private static HttpServer twilio;
    private static final CountDownLatch entered = new CountDownLatch(1);
    private static final CountDownLatch release = new CountDownLatch(1);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        twilio = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        twilio.createContext("/", exchange -> {
            entered.countDown();
            try {
                release.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] body = "{\"status\":\"sent\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        twilio.start();
        registry.add("app.notifications.twilio.account-sid", () -> "ACslow");
        registry.add("app.notifications.twilio.auth-token", () -> "slow-secret");
        registry.add("app.notifications.twilio.from-number", () -> "+15005550006");
        registry.add("app.notifications.twilio.base-url", () -> "http://localhost:" + twilio.getAddress().getPort());
        registry.add("app.notification.delivery-reconciliation.enabled", () -> "true");
        registry.add("app.notification.delivery-reconciliation.interval", () -> "1s");
        registry.add("app.opt-out-inbox.enabled", () -> "true");
        registry.add("app.notification.retry.enabled", () -> "true");
        registry.add("app.notification.retry.poll-interval", () -> "1s");
    }

    @AfterAll
    static void stop() {
        release.countDown();
        twilio.stop(0);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private OptOutInboxJob inbox;

    @MockitoSpyBean
    private NotificationRetryJob retries;

    @MockitoSpyBean
    private NotificationSender notificationSender;

    @Test
    void aSlowTwilioDoesNotDelayTheOptOutsOrTheRetries() throws Exception {
        Session clinic = register("Clinique Slow", "slow@rosemont.ca");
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

        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline
                && jdbc.queryForList("SELECT id FROM notification_outbox WHERE provider_message_id = ?", Long.class, SID)
                        .isEmpty()) {
            Thread.sleep(20);
        }
        jdbc.update("""
                UPDATE notification_outbox SET provider_accepted_at = '2027-01-15 11:57:00.000000'
                WHERE provider_message_id = ?""", SID);

        try {
            assertThat(entered.await(8, TimeUnit.SECONDS)).isTrue();
            org.mockito.Mockito.clearInvocations(inbox, retries);
            verify(inbox, timeout(3_500).atLeastOnce()).applyDue();
            verify(retries, timeout(3_500).atLeastOnce()).dispatchDue();
        } finally {
            release.countDown();
        }
    }
}
