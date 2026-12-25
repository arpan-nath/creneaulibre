package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Twilio, Resend et routage entre canaux : appels réels à un serveur HTTP local, jamais au réseau externe. */
@ExtendWith(OutputCaptureExtension.class)
class NativeProvidersTest {

    private static final String CLAIM_URL = "http://localhost:3000/claim/abc";
    private static final String TWILIO_PATH = "/2010-04-01/Accounts/AC123/Messages.json";
    private static final String[] TWILIO = {
            "app.notifications.twilio.account-sid=AC123",
            "app.notifications.twilio.auth-token=twilio-secret",
            "app.notifications.twilio.from-number=+15005550006"};
    private static final String[] RESEND = {
            "app.notifications.resend.api-key=re_secret",
            "app.notifications.resend.from-email=CréneauLibre <offres@example.com>"};

    private record Received(String method, String path, String authorization, String contentType, String body) {
    }

    private final List<Received> received = new CopyOnWriteArrayList<>();
    private volatile int responseStatus = 200;
    private volatile Duration responseDelay = Duration.ZERO;
    private HttpServer server;
    private String baseUrl;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(context -> context.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class,
                    HttpMessageConvertersAutoConfiguration.class, RestClientAutoConfiguration.class))
            .withUserConfiguration(NotificationConfig.class)
            .withPropertyValues("spring.profiles.active=test", "app.notifications.connect-timeout=500ms",
                    "app.notifications.read-timeout=300ms");

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            received.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("Content-Type"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            try {
                Thread.sleep(responseDelay);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            // Comme les vrais services, l'erreur cite la requête : ce corps ne doit pas être journalisé.
            byte[] body = "{\"message\": \"refus pour +15145550199 marie@example.com\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(responseStatus, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        baseUrl = "http://localhost:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsAnSmsThroughTwilio(CapturedOutput output) {
        responseStatus = 201;
        withProviders(baseUrl, "", sender -> sender.send(notification(Channel.SMS)));

        assertThat(received).singleElement().satisfies(request -> {
            assertThat(request.method()).isEqualTo("POST");
            assertThat(request.path()).isEqualTo(TWILIO_PATH);
            assertThat(request.authorization()).isEqualTo("Basic " + Base64.getEncoder()
                    .encodeToString("AC123:twilio-secret".getBytes(StandardCharsets.UTF_8)));
            assertThat(request.contentType()).startsWith("application/x-www-form-urlencoded");
            Map<String, String> form = form(request.body());
            assertThat(form).containsOnlyKeys("To", "From", "Body")
                    .containsEntry("To", "+15145550199").containsEntry("From", "+15005550006");
            assertThat(form.get("Body")).contains(
                    CLAIM_URL, "Clinique Rosemont", "Nettoyage & détartrage", "Reply STOP to unsubscribe");
        });
        assertNothingLeaked(output);
    }

    @Test
    void sendsAnEmailThroughResend(CapturedOutput output) {
        withProviders(baseUrl + "/", "", sender -> sender.send(notification(Channel.EMAIL)));

        assertThat(received).singleElement().satisfies(request -> {
            assertThat(request.method()).isEqualTo("POST");
            assertThat(request.path()).isEqualTo("/emails");
            assertThat(request.authorization()).isEqualTo("Bearer re_secret");
            assertThat(request.contentType()).startsWith("application/json");
            JsonNode mail = new ObjectMapper().readTree(request.body());
            assertThat(mail.fieldNames()).toIterable().containsExactlyInAnyOrder("from", "to", "subject", "text");
            assertThat(mail.get("from").asText()).isEqualTo("CréneauLibre <offres@example.com>");
            assertThat(mail.get("to").toString()).isEqualTo("[\"marie@example.com\"]");
            assertThat(mail.get("subject").asText()).contains("Clinique Rosemont");
            assertThat(mail.get("text").asText())
                    .contains(CLAIM_URL, "Clinique Rosemont", "Nettoyage & détartrage");
        });
        assertNothingLeaked(output);
    }

    @ParameterizedTest
    @CsvSource({"SMS,302", "SMS,400", "SMS,401", "SMS,429", "SMS,500", "SMS,503",
            "EMAIL,302", "EMAIL,401", "EMAIL,422", "EMAIL,429", "EMAIL,500", "EMAIL,503"})
    void logsAndSwallowsANon2xxStatus(Channel channel, int status, CapturedOutput output) {
        responseStatus = status;
        withProviders(baseUrl, "", sender ->
                assertThatCode(() -> sender.send(notification(channel))).doesNotThrowAnyException());

        assertThat(received).hasSize(1);
        assertThat(output).contains("Échec d'envoi " + channel, String.valueOf(status));
        assertNothingLeaked(output);
    }

    @ParameterizedTest
    @EnumSource(Channel.class)
    void givesUpOnASlowProvider(Channel channel, CapturedOutput output) {
        responseDelay = Duration.ofSeconds(3);
        withProviders(baseUrl, "", sender -> {
            long start = System.nanoTime();

            assertThatCode(() -> sender.send(notification(channel))).doesNotThrowAnyException();

            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
        });
        assertThat(output).contains("Échec d'envoi " + channel);
        assertNothingLeaked(output);
    }

    @ParameterizedTest
    @EnumSource(Channel.class)
    void swallowsAConnectionFailure(Channel channel, CapturedOutput output) throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        withProviders("http://localhost:" + closedPort, "", sender ->
                assertThatCode(() -> sender.send(notification(channel))).doesNotThrowAnyException());

        assertThat(output).contains("Échec d'envoi " + channel);
        assertNothingLeaked(output);
    }

    @Test
    void nativeProvidersTakePrecedenceOverTheWebhook() {
        withProviders(baseUrl, baseUrl + "/hook", this::sendBoth);

        assertThat(received).extracting(Received::path).containsExactly(TWILIO_PATH, "/emails");
    }

    @Test
    void theWebhookReceivesTheChannelWithoutANativeProvider() {
        with(TWILIO, baseUrl, baseUrl + "/hook", this::sendBoth);
        assertThat(received).extracting(Received::path).containsExactly(TWILIO_PATH, "/hook");
        // Les identifiants d'un fournisseur ne sont jamais transmis à un autre.
        assertThat(received.getLast().authorization()).isNull();

        received.clear();
        with(RESEND, baseUrl, baseUrl + "/hook", this::sendBoth);
        assertThat(received).extracting(Received::path).containsExactly("/hook", "/emails");
        assertThat(received.getFirst().authorization()).isNull();
    }

    @Test
    void theOtherChannelIsLoggedInTestWithoutAWebhook(CapturedOutput output) {
        with(TWILIO, baseUrl, "", this::sendBoth);

        assertThat(received).extracting(Received::path).containsExactly(TWILIO_PATH);
        assertThat(output).contains("Notification EMAIL").doesNotContain("Notification SMS");
    }

    private void sendBoth(NotificationSender sender) {
        sender.send(notification(Channel.SMS));
        sender.send(notification(Channel.EMAIL));
    }

    private static OfferNotification notification(Channel channel) {
        return new OfferNotification(channel, channel == Channel.SMS ? "+15145550199" : "marie@example.com",
                CLAIM_URL, "Marie Gagnon", "Clinique Rosemont", "Nettoyage & détartrage",
                Instant.parse("2027-01-15T14:30:00Z"), Instant.parse("2027-01-15T12:30:00Z"));
    }

    private static Map<String, String> form(String body) {
        return Arrays.stream(body.split("&")).map(pair -> pair.split("=", 2)).collect(Collectors.toMap(
                pair -> pair[0], pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
    }

    private static void assertNothingLeaked(CapturedOutput output) {
        assertThat(output).doesNotContain("twilio-secret", "re_secret", "+15145550199", "marie@example.com",
                "/claim/abc", "Marie Gagnon",
                Base64.getEncoder().encodeToString("AC123:twilio-secret".getBytes(StandardCharsets.UTF_8)));
    }

    private void withProviders(String providersUrl, String webhookUrl, Consumer<NotificationSender> test) {
        with(Stream.of(TWILIO, RESEND).flatMap(Stream::of).toArray(String[]::new), providersUrl, webhookUrl, test);
    }

    private void with(String[] providers, String providersUrl, String webhookUrl, Consumer<NotificationSender> test) {
        runner.withPropertyValues(providers)
                .withPropertyValues("app.notifications.webhook-url=" + webhookUrl,
                        "app.notifications.twilio.base-url=" + providersUrl,
                        "app.notifications.resend.base-url=" + providersUrl)
                .run(context -> test.accept(context.getBean(NotificationSender.class)));
    }
}
