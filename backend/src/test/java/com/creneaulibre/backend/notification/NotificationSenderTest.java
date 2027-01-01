package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;

import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Journalisation, et appels réels à un serveur HTTP local ; choix de l'expéditeur : {@link NotificationConfigTest}. */
@ExtendWith(OutputCaptureExtension.class)
class NotificationSenderTest {

    private static final OfferNotification NOTIFICATION = new OfferNotification(
            Channel.SMS, "+15145550199", "http://localhost:3000/claim/abc", "Marie", "Clinique Rosemont",
            "Nettoyage dentaire", Instant.parse("2027-01-15T14:30:00Z"), Instant.parse("2027-01-15T12:30:00Z"),
            7L, null, null);

    private final List<String> received = new CopyOnWriteArrayList<>();
    private volatile int responseStatus = 204;
    private volatile Duration responseDelay = Duration.ZERO;
    private HttpServer server;
    private String url;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            // Comme dans l'application : conversion de « 500ms » en Duration.
            .withInitializer(context -> context.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class,
                    HttpMessageConvertersAutoConfiguration.class, RestClientAutoConfiguration.class))
            .withUserConfiguration(NotificationConfig.class)
            .withBean(InboundOptOuts.class, () -> mock(InboundOptOuts.class))
            .withBean(OpsAlertService.class, () -> mock(OpsAlertService.class))
            .withPropertyValues("spring.profiles.active=test", "app.notifications.connect-timeout=500ms",
                    "app.notifications.read-timeout=300ms");

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/hook", exchange -> {
            received.add(exchange.getRequestMethod() + " " + exchange.getRequestHeaders().getFirst("Content-Type")
                    + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try {
                Thread.sleep(responseDelay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.getResponseHeaders().add("Location", "/ailleurs");
            exchange.sendResponseHeaders(responseStatus, -1);
            exchange.close();
        });
        server.start();
        url = "http://localhost:" + server.getAddress().getPort() + "/hook";
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void theLogSenderLogsTheChannelWithoutAnyPatientData(CapturedOutput output) {
        DeliveryResult result = new LogNotificationSender().send(NOTIFICATION);

        // The outbox must not say that the patient received something.
        assertThat(result).isEqualTo(DeliveryResult.refused("NO_PROVIDER"));
        assertThat(output).contains("Notification SMS not sent")
                .doesNotContain("+15145550199", "/claim/abc", "Marie");
    }

    @Test
    void postsJsonToTheWebhookWhenConfigured() {
        withWebhook(url, sender -> {
            assertThat(sender).isInstanceOf(WebhookNotificationSender.class);

            sender.send(NOTIFICATION);

            assertThat(received).singleElement().satisfies(request -> {
                assertThat(request).startsWith("POST application/json ");
                assertThat(new ObjectMapper().readTree(request.substring(request.indexOf('{'))))
                        .isEqualTo(new ObjectMapper().readTree("""
                                {"channel": "SMS", "recipient": "+15145550199",
                                 "claimUrl": "http://localhost:3000/claim/abc", "patientName": "Marie",
                                 "clinicName": "Clinique Rosemont", "serviceName": "Nettoyage dentaire",
                                 "startsAt": "2027-01-15T14:30:00Z",
                                 "expiresAt": "2027-01-15T12:30:00Z", "waitlistEntryId": 7,
                                 "unsubscribeUrl": null, "oneClickUnsubscribeUrl": null}
                                """));
            });
        });
    }

    /** Une redirection n'est pas une livraison : elle n'est ni suivie ni considérée comme un succès. */
    @ParameterizedTest
    @ValueSource(ints = {302, 400, 500, 503})
    void logsAndSwallowsANon2xxStatus(int status, CapturedOutput output) {
        responseStatus = status;
        withWebhook(url, sender -> {
            assertThatCode(() -> sender.send(NOTIFICATION)).doesNotThrowAnyException();

            assertThat(received).hasSize(1);
            assertFailureLogged(output);
            assertThat(output).contains(String.valueOf(status));
        });
    }

    @Test
    void givesUpOnASlowWebhook(CapturedOutput output) {
        responseDelay = Duration.ofSeconds(3);
        withWebhook(url, sender -> {
            long start = System.nanoTime();

            assertThatCode(() -> sender.send(NOTIFICATION)).doesNotThrowAnyException();

            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
            assertFailureLogged(output);
        });
    }

    @Test
    void swallowsAConnectionFailure(CapturedOutput output) throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        withWebhook("http://localhost:" + closedPort + "/hook", sender -> {
            assertThatCode(() -> sender.send(NOTIFICATION)).doesNotThrowAnyException();

            assertFailureLogged(output);
        });
    }

    /** Le lien permet de réclamer le créneau : il n'a pas sa place dans les journaux d'erreur. */
    private static void assertFailureLogged(CapturedOutput output) {
        assertThat(output).contains("Échec d'envoi").doesNotContain("+15145550199", "/claim/abc");
    }

    private void withWebhook(String webhookUrl, Consumer<NotificationSender> test) {
        runner.withPropertyValues("app.notifications.webhook-url=" + webhookUrl)
                .run(context -> test.accept(context.getBean(NotificationSender.class)));
    }
}
