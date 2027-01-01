package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.creneaulibre.backend.FixedClockConfig;
import com.creneaulibre.backend.MutableClock;
import com.creneaulibre.backend.notification.NotificationProperties.Resend;
import com.creneaulibre.backend.notification.NotificationProperties.Twilio;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.security.AdminProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.web.client.RestClient;

/** Real HTTP calls to a local stand-in for Resend. */
@ExtendWith(OutputCaptureExtension.class)
class OpsAlertServiceTest {

    private static final String ADMINS = "Ops@example.com, second@example.com";

    private final MutableClock clock = new MutableClock(FixedClockConfig.NOW);
    private final List<JsonNode> received = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/emails", exchange -> {
            received.add(new ObjectMapper().readTree(exchange.getRequestBody().readAllBytes()));
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsOneSummaryToTheAdministrators() {
        OpsAlertService alerts = alerts(true, ADMINS, "re_secret");
        alerts.recordFailure(Channel.SMS, "TWILIO_21211");
        alerts.recordFailure(Channel.EMAIL, "RESEND_HTTP_503");
        alerts.recordFailure(Channel.SMS, "TWILIO_21211");
        assertThat(received).as("never in the thread that sends the messages").isEmpty();

        alerts.sendIfDue();

        assertThat(received).singleElement().satisfies(mail -> {
            assertThat(mail.fieldNames()).toIterable().containsExactlyInAnyOrder("from", "to", "subject", "text");
            assertThat(mail.get("from").asText()).isEqualTo("offres@example.com");
            assertThat(mail.get("to")).extracting(JsonNode::asText)
                    .containsExactlyInAnyOrder("ops@example.com", "second@example.com");
            assertThat(mail.get("subject").asText()).contains("3");
            assertThat(mail.get("text").asText())
                    .contains("3 message(s)", "EMAIL RESEND_HTTP_503: 1", "SMS TWILIO_21211: 2")
                    .doesNotContain("@", "http", "+1");
        });
    }

    @Test
    void sendsAtMostOneAlertPerWindow() {
        OpsAlertService alerts = alerts(true, ADMINS, "re_secret");
        // A failure every 15 seconds for 44 minutes, as often as the job runs.
        for (int i = 0; i < 4 * 44; i++) {
            alerts.recordFailure(Channel.SMS, "TWILIO_HTTP_503");
            alerts.sendIfDue();
            clock.advance(Duration.ofSeconds(15));
        }

        assertThat(received).hasSize(3);
        assertThat(received).extracting(mail -> mail.get("subject").asText().replaceAll("\\D+", ""))
                .containsExactly("1", "60", "60");
    }

    @Test
    void sendsNothingWithoutAFailure() {
        OpsAlertService alerts = alerts(true, ADMINS, "re_secret");
        alerts.sendIfDue();
        alerts.recordFailure(Channel.SMS, "TWILIO_21211");
        alerts.sendIfDue();
        clock.advance(Duration.ofHours(1));
        alerts.sendIfDue();

        assertThat(received).hasSize(1);
    }

    @Test
    void sendsNothingWhenDisabled() {
        OpsAlertService alerts = alerts(false, ADMINS, "re_secret");
        alerts.recordFailure(Channel.SMS, "TWILIO_21211");
        alerts.sendIfDue();

        assertThat(received).isEmpty();
    }

    @Test
    void warnsAtStartupWhenItCannotWork(CapturedOutput output) {
        for (OpsAlertService alerts : List.of(alerts(true, " ", "re_secret"), alerts(true, ADMINS, ""))) {
            alerts.recordFailure(Channel.SMS, "TWILIO_21211");
            assertThatCode(alerts::sendIfDue).doesNotThrowAnyException();
        }

        assertThat(received).isEmpty();
        assertThat(output).contains("OPS_ALERT_EMAIL_ENABLED", "ADMIN_EMAILS", "RESEND_API_KEY")
                .doesNotContain("example.com", "re_secret");
    }

    /** The alert about a failure must not cause another one. */
    @ParameterizedTest
    @ValueSource(ints = {302, 401, 429, 503})
    void aFailedAlertIsLoggedAndNotRepeated(int status, CapturedOutput output) {
        this.status = status;
        OpsAlertService alerts = alerts(true, ADMINS, "re_secret");
        alerts.recordFailure(Channel.SMS, "TWILIO_21211");

        for (int i = 0; i < 200; i++) {
            assertThatCode(alerts::sendIfDue).doesNotThrowAnyException();
            clock.advance(Duration.ofSeconds(15));
        }

        assertThat(received).hasSize(1);
        assertThat(output).contains("OPS_ALERT_NOT_SENT").doesNotContain("example.com", "re_secret");
    }

    @Test
    void countsTheFailuresOfAllTheThreads() throws Exception {
        OpsAlertService alerts = alerts(true, ADMINS, "re_secret");
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 1000; i++) {
                pool.execute(() -> alerts.recordFailure(Channel.SMS, "TWILIO_21211"));
            }
        }
        alerts.sendIfDue();

        assertThat(received.getFirst().get("text").asText()).contains("SMS TWILIO_21211: 1000");
    }

    @Test
    void refusesAnInvalidWindow() {
        assertThatThrownBy(() -> new OpsAlertProperties(true, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("app.ops-alert.window");
    }

    private OpsAlertService alerts(boolean enabled, String admins, String apiKey) {
        String url = "http://localhost:" + server.getAddress().getPort();
        NotificationProperties notifications = new NotificationProperties("", Duration.ofSeconds(2),
                Duration.ofSeconds(5), new Twilio("", "", "", "", ""),
                new Resend(apiKey, apiKey.isEmpty() ? "" : "offres@example.com", url), false);
        return new OpsAlertService(new OpsAlertProperties(enabled, Duration.ofMinutes(15)), notifications,
                new AdminProperties(admins, ""), RestClient.builder(), clock);
    }
}
