package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * The patients claim while Twilio takes 5 seconds to answer, with the real executor, sender and HTTP client. The frontend
 * gives up after 15 seconds: a claim must not wait for any message, not even its own.
 */
@TestPropertySource(properties = "app.notifications.read-timeout=9s")
@Timeout(60)
class ClaimDuringSlowSendTest extends ApiTestSupport {

    private static final Duration DELAY = Duration.ofSeconds(5);

    private static final AtomicInteger RECEIVED = new AtomicInteger();
    private static final AtomicInteger ANSWERED = new AtomicInteger();
    private static HttpServer twilio;
    private static ExecutorService serverThreads;

    @DynamicPropertySource
    static void slowTwilio(DynamicPropertyRegistry registry) throws IOException {
        twilio = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        serverThreads = Executors.newCachedThreadPool();
        twilio.setExecutor(serverThreads);
        twilio.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            RECEIVED.incrementAndGet();
            try {
                Thread.sleep(DELAY);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ANSWERED.incrementAndGet();
            exchange.sendResponseHeaders(201, 2);
            exchange.getResponseBody().write("{}".getBytes(StandardCharsets.UTF_8));
            exchange.close();
        });
        twilio.start();
        registry.add("app.notifications.twilio.account-sid", () -> "AC123");
        registry.add("app.notifications.twilio.auth-token", () -> "twilio-secret");
        registry.add("app.notifications.twilio.from-number", () -> "+15005550006");
        registry.add("app.notifications.twilio.base-url", () -> "http://localhost:" + twilio.getAddress().getPort());
    }

    @AfterAll
    static void stopServer() {
        twilio.stop(0);
        serverThreads.shutdownNow();
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aClaimIsCommittedInLessThanASecondWhileTwilioIsSlow() throws Exception {
        RECEIVED.set(0);
        ANSWERED.set(0);
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        join(clinic, "Marie", "+15145550101");
        join(clinic, "Paul", "+15145550102");
        long slot = createdId(postAs(clinic.token(), clinic.path("/slots"),
                slotBody(clinic.serviceId(), "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));
        postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.offersSent").value(2));
        // Both calls are in progress: that of the winner, and that of the patient whose offer the claim supersedes.
        await().atMost(Duration.ofSeconds(4)).until(() -> RECEIVED.get() == 2);
        String token = jdbc.queryForList("SELECT token FROM slot_offers ORDER BY id", String.class).getFirst();

        long start = System.nanoTime();
        postAs(null, "/api/public/offers/" + token + "/claim", null).andExpect(status().isOk());
        Duration claim = Duration.ofNanos(System.nanoTime() - start);

        assertThat(ANSWERED).as("calls already over").hasValue(0);
        assertThat(claim).isLessThan(Duration.ofSeconds(1));
        assertThat(jdbc.queryForObject("SELECT status FROM slots", String.class)).isEqualTo("CLAIMED");
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(jdbc.queryForList(
                "SELECT status FROM notification_outbox", String.class)).isEqualTo(List.of("SENT", "SENT")));
    }

    private void join(Session clinic, String name, String phone) throws Exception {
        createdId(postAs(clinic.token(), clinic.path("/waitlist"), """
                {"serviceId": %d, "patientName": "%s", "patientPhone": "%s", "notifyChannel": "SMS",
                 "smsConsentAttested": true}
                """.formatted(clinic.serviceId(), name, phone)));
    }
}
