package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.MutableClock;
import com.creneaulibre.backend.notification.NotificationRetryJob;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;

/**
 * Retries when NOTIFICATION_WEBHOOK_URL is the provider of both channels. Nothing proves that the service behind it
 * recognizes a second request: a message that it may have sent is never sent again, not even an email.
 */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {"app.notification.retry.jitter-factor=0", "app.notifications.read-timeout=400ms"})
class WebhookRetryTest extends ApiTestSupport {

    private static final MutableClock CLOCK = new MutableClock(NOW);
    private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();
    private static volatile int firstStatus;
    private static volatile Duration firstDelay;
    private static volatile TaskExecutor delegate;
    private static HttpServer server;
    private static ExecutorService serverThreads;

    @TestBean(name = "fixedClock")
    private Clock clock;

    static Clock clock() {
        return CLOCK;
    }

    @TestBean(name = "notificationExecutor")
    private TaskExecutor executor;

    static TaskExecutor executor() {
        return task -> delegate.execute(task);
    }

    /** Only the first request fails. */
    @DynamicPropertySource
    static void webhook(DynamicPropertyRegistry registry) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.createContext("/hook", exchange -> {
            exchange.getRequestBody().readAllBytes();
            REQUESTS.add(exchange.getRequestURI().getPath());
            boolean first = REQUESTS.size() == 1;
            if (first) {
                try {
                    Thread.sleep(firstDelay);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            exchange.sendResponseHeaders(first ? firstStatus : 204, -1);
            exchange.close();
        });
        server.start();
        registry.add("app.notifications.webhook-url",
                () -> "http://localhost:" + server.getAddress().getPort() + "/hook");
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
        serverThreads.shutdownNow();
    }

    @Autowired
    private NotificationRetryJob job;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        CLOCK.set(NOW);
        REQUESTS.clear();
        firstStatus = 204;
        firstDelay = Duration.ZERO;
        delegate = Runnable::run;
    }

    @ParameterizedTest
    @CsvSource({"SMS, 500", "SMS, 503", "SMS, 408", "EMAIL, 500", "EMAIL, 503", "EMAIL, 408"})
    void anAmbiguousAnswerIsNotRetried(String channel, int status, CapturedOutput output) throws Exception {
        firstStatus = status;
        offer(channel);
        retryUntilTheEndOfTheOffer();

        assertFailedAfterOneRequest(channel, "WEBHOOK_HTTP_" + status + "_AMBIGUOUS", output);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SMS", "EMAIL"})
    void aMessageWithoutAnAnswerIsNotRetried(String channel, CapturedOutput output) throws Exception {
        firstDelay = Duration.ofSeconds(1);
        offer(channel);
        retryUntilTheEndOfTheOffer();

        assertFailedAfterOneRequest(channel, "WEBHOOK_READ_TIMEOUT_AMBIGUOUS", output);
    }

    /** The application stopped during the call. */
    @ParameterizedTest
    @ValueSource(strings = {"SMS", "EMAIL"})
    void anInterruptedMessageIsNotSentAgain(String channel, CapturedOutput output) throws Exception {
        delegate = task -> { };
        offer(channel);
        delegate = Runnable::run;
        jdbc.update("UPDATE notification_outbox SET attempt_count = 1, last_error_code = 'SEND_STARTED', "
                + "claimed_until = '2027-01-15 11:59:59'");
        retryUntilTheEndOfTheOffer();

        assertThat(REQUESTS).isEmpty();
        assertThat(row()).isEqualTo(channel + " FAILED 1 SEND_INTERRUPTED_AMBIGUOUS");
        assertThat(output).contains("NOTIFICATION_DELIVERY_FAILED");
    }

    /** Refused before being processed. */
    @ParameterizedTest
    @ValueSource(strings = {"SMS", "EMAIL"})
    void aRateLimitIsRetried(String channel) throws Exception {
        firstStatus = 429;
        offer(channel);
        assertThat(row()).isEqualTo(channel + " PENDING 1 WEBHOOK_HTTP_429");
        retryUntilTheEndOfTheOffer();

        assertThat(REQUESTS).hasSize(2);
        assertThat(row()).isEqualTo(channel + " SENT 2 null");
    }

    private void assertFailedAfterOneRequest(String channel, String code, CapturedOutput output) {
        assertThat(REQUESTS).hasSize(1);
        assertThat(row()).isEqualTo(channel + " FAILED 1 " + code);
        assertThat(output).contains("NOTIFICATION_DELIVERY_FAILED", "errorCode=" + code)
                .doesNotContain("marie@example.com", "+15145550101");
    }

    private void retryUntilTheEndOfTheOffer() {
        for (int minute = 1; minute < 30; minute++) {
            CLOCK.advance(Duration.ofMinutes(1));
            job.dispatchDue();
        }
    }

    private String row() {
        return jdbc.queryForObject("SELECT channel, status, attempt_count, last_error_code FROM notification_outbox",
                (rs, row) -> String.join(" ", rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)));
    }

    private void offer(String channel) throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        createdId(postAs(clinic.token(), clinic.path("/waitlist"), """
                {"serviceId": %d, "patientName": "Marie Gagnon", "patientEmail": "marie@example.com",
                 "patientPhone": "+15145550101", "notifyChannel": "%s", "smsConsentAttested": true,
                 "emailConsentAttested": true}
                """.formatted(clinic.serviceId(), channel)));
        long slot = createdId(postAs(clinic.token(), clinic.path("/slots"),
                slotBody(clinic.serviceId(), "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));
        postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.offersSent").value(1));
    }
}
