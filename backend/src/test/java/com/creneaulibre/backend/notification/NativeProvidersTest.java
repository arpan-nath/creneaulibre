package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.creneaulibre.backend.consent.InboundOptOut.Type;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.domain.ConsentTexts;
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
import org.springframework.web.client.RestClient;

/** Twilio, Resend et routage entre canaux : appels réels à un serveur HTTP local, jamais au réseau externe. */
@ExtendWith(OutputCaptureExtension.class)
class NativeProvidersTest {

    private static final String CLAIM_URL = "http://localhost:3000/claim/abc";
    private static final String UNSUBSCRIBE_URL = "http://localhost:3000/unsubscribe/def";
    private static final String ONE_CLICK_URL = "http://localhost:8080/api/public/unsubscribe/def";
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
    private volatile String responseBody = "{\"message\": \"refus pour +15145550199 marie@example.com\"}";
    private volatile Duration responseDelay = Duration.ZERO;
    private HttpServer server;
    private String baseUrl;

    private final InboundOptOuts optOuts = mock();
    private final OpsAlertService alerts = mock();

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(context -> context.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class,
                    HttpMessageConvertersAutoConfiguration.class, RestClientAutoConfiguration.class))
            .withUserConfiguration(NotificationConfig.class)
            .withBean(InboundOptOuts.class, () -> optOuts)
            .withBean(OpsAlertService.class, () -> alerts)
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
            byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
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
                    CLAIM_URL, "Clinique Rosemont", "Nettoyage & détartrage", "Reply STOP to unsubscribe",
                    ConsentTexts.SMS_STOP_NOTICE_FR, ConsentTexts.SMS_STOP_NOTICE_EN);
        });
        assertNothingLeaked(output);
    }

    /** One character outside of GSM-7 more than doubles the price of the message. */
    @ParameterizedTest
    @CsvSource({
            "Clinique Rosemont,             Nettoyage & détartrage",
            "Santé Où-là,                   Première visite à domicile",
            "Clinica Niño,                  Réévaluation (50 %)"})
    void theSmsStaysInGsm7(String clinic, String service) {
        responseStatus = 201;
        withProviders(baseUrl, "", sender -> sender.send(notification(Channel.SMS, clinic, service)));

        String text = form(received.getFirst().body()).get("Body");
        assertThat(text).contains(clinic, service, CLAIM_URL);
        assertThat(Gsm7.unsupported(text)).isEmpty();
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
            assertThat(mail.fieldNames()).toIterable().containsExactlyInAnyOrder(
                    "from", "to", "subject", "text", "headers");
            assertThat(mail.get("from").asText()).isEqualTo("CréneauLibre <offres@example.com>");
            assertThat(mail.get("to").toString()).isEqualTo("[\"marie@example.com\"]");
            assertThat(mail.get("subject").asText()).contains("Clinique Rosemont");
            assertThat(mail.get("text").asText())
                    .contains(CLAIM_URL, "Clinique Rosemont", "Nettoyage & détartrage", UNSUBSCRIBE_URL,
                            ConsentTexts.EMAIL_UNSUBSCRIBE_NOTICE_FR, ConsentTexts.EMAIL_UNSUBSCRIBE_NOTICE_EN);
            // RFC 8058.
            assertThat(mail.get("headers")).isEqualTo(new ObjectMapper().createObjectNode()
                    .put("List-Unsubscribe", "<" + ONE_CLICK_URL + ">")
                    .put("List-Unsubscribe-Post", "List-Unsubscribe=One-Click"));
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
    void recordsTheOptOutReportedByTwilio(CapturedOutput output) {
        responseStatus = 400;
        responseBody = "{\"code\": 21610, \"message\": \"Attempt to send to unsubscribed recipient +15145550199\"}";
        withProviders(baseUrl, "", sender -> sender.send(notification(Channel.SMS)));

        verify(optOuts).recordSms(Type.CARRIER_21610, "+15145550199", 7L);
        assertThat(output).contains("21610", "entry 7");
        assertNothingLeaked(output);
    }

    @Test
    void aFailureToRecordTheOptOutLeaksNothing(CapturedOutput output) {
        responseStatus = 400;
        responseBody = "{\"code\": 21610}";
        doThrow(new IllegalStateException("+15145550199")).when(optOuts).recordSms(any(), any(), any());
        withProviders(baseUrl, "", sender ->
                assertThatCode(() -> sender.send(notification(Channel.SMS))).doesNotThrowAnyException());

        assertThat(output).contains("IllegalStateException");
        assertNothingLeaked(output);
    }

    /** TWILIO_21610 is not alerted, since the patient chose it: this failure would otherwise only be in the logs. */
    @Test
    void aFailureToRecordTheOptOutIsAlerted(CapturedOutput output) {
        responseStatus = 400;
        responseBody = "{\"code\": 21610}";
        withProviders(baseUrl, "", sender -> sender.send(notification(Channel.SMS)));
        verifyNoInteractions(alerts);

        doThrow(new IllegalStateException("+15145550199")).when(optOuts).recordSms(any(), any(), any());
        withProviders(baseUrl, "", sender -> sender.send(notification(Channel.SMS)));

        verify(alerts).recordFailure(Channel.SMS, "CARRIER_OPT_OUT_NOT_RECORDED");
        verifyNoMoreInteractions(alerts);
        assertThat(output.getOut().lines().filter(line -> line.contains("CARRIER_OPT_OUT_NOT_RECORDED")))
                .singleElement().asString().contains("ERROR", "entry 7", "IllegalStateException");
        assertNothingLeaked(output);
    }

    /** Only the exceptions are handled there: an Error must reach the handler that shuts the application down. */
    @Test
    void anErrorWhileRecordingTheOptOutIsNotSwallowed(CapturedOutput output) {
        responseStatus = 400;
        responseBody = "{\"code\": 21610}";
        Error error = new NoClassDefFoundError("+15145550199");
        doThrow(error).when(optOuts).recordSms(any(), any(), any());
        withProviders(baseUrl, "", sender ->
                assertThatThrownBy(() -> sender.send(notification(Channel.SMS))).isSameAs(error));

        assertNothingLeaked(output);
    }

    /** JdkClientHttpRequest wraps an Error of the HTTP client in an IOException, then RestClient in an exception. */
    @Test
    void anErrorOfTheHttpClientIsNotSwallowed(CapturedOutput output) {
        // With a cause of its own.
        Error error = new ExceptionInInitializerError(new IllegalStateException("+15145550199"));
        RestClient client = RestClient.builder().requestFactory((url, method) -> {
            throw new IOException("+15145550199", error);
        }).build();

        assertThatThrownBy(() -> NotificationHttp.send(client.post().uri(baseUrl), Channel.SMS, "Twilio"))
                .isSameAs(error);

        assertNothingLeaked(output);
    }

    /** Another error of Twilio, an unreadable body, a success, or the same code from the other provider. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "SMS|400|{\"code\": 21211}", "SMS|400|{\"code\": \"x\"}", "SMS|400|[21610]", "SMS|400|21610", "SMS|500|<html>",
            "SMS|400|''", "SMS|201|{\"code\": 21610}", "EMAIL|400|{\"code\": 21610}"})
    void anyOtherResponseIsNotAnOptOut(Channel channel, int status, String body) {
        responseStatus = status;
        responseBody = body;
        withProviders(baseUrl, "", sender ->
                assertThatCode(() -> sender.send(notification(channel))).doesNotThrowAnyException());

        verifyNoInteractions(optOuts);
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

    @Test
    void twilioIncludesStatusCallbackAndCapturesSid(CapturedOutput output) {
        responseStatus = 201;
        responseBody = "{\"sid\": \"SM0123456789abcdef0123456789abcdef\", \"status\": \"queued\"}";
        runner.withPropertyValues(TWILIO)
                .withPropertyValues(
                        "app.notifications.twilio.base-url=" + baseUrl,
                        "app.api-public-base-url=https://api.creneaulibre.ca/")
                .run(context -> {
                    NotificationSender sender = context.getBean(NotificationSender.class);
                    DeliveryResult result = sender.send(notification(Channel.SMS));
                    assertThat(result.outcome()).isEqualTo(DeliveryResult.Outcome.SENT);
                    assertThat(result.providerMessageId()).isEqualTo("SM0123456789abcdef0123456789abcdef");
                });

        assertThat(received).hasSize(1);
        Map<String, String> params = form(received.getFirst().body());
        assertThat(params).containsEntry("StatusCallback", "https://api.creneaulibre.ca/api/webhooks/twilio/status#rc=3&rp=ct,rt,5xx");
        assertNothingLeaked(output);
    }

    /** M1: no StatusCallback for an absent, empty, local or non-https public API address. */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.NullAndEmptySource
    @org.junit.jupiter.params.provider.ValueSource(strings = {"   ", "https://localhost:8080", "https://localhost",
            "http://localhost:8080", "https://127.0.0.1", "http://api.creneaulibre.ca", "https://app.localhost", "https://localhost.", "https://10.0.0.8", "https://192.168.1.4", "https://172.16.0.2", "https://169.254.1.1"})
    void twilioSendsNoStatusCallbackForAnAbsentLocalOrNonHttpsAddress(String apiBaseUrl) {
        responseStatus = 201;
        responseBody = "{\"sid\": \"SM0123456789abcdef0123456789abcdef\"}";
        var configured = runner.withPropertyValues(TWILIO)
                .withPropertyValues("app.notifications.twilio.base-url=" + baseUrl);
        (apiBaseUrl == null ? configured : configured.withPropertyValues("app.api-public-base-url=" + apiBaseUrl))
                .run(context -> context.getBean(NotificationSender.class).send(notification(Channel.SMS)));

        assertThat(received).hasSize(1);
        assertThat(form(received.getFirst().body())).doesNotContainKey("StatusCallback");
    }

    /** m8: only Twilio answers with a message SID; a webhook answer with a "sid" field is not stored. */
    @Test
    void theGenericWebhookSidIsNotStored() {
        responseStatus = 200;
        responseBody = "{\"sid\": \"SM0123456789abcdef0123456789abcdef\"}";
        runner.withPropertyValues("app.notifications.webhook-url=" + baseUrl + "/hook")
                .run(context -> {
                    NotificationSender sender = context.getBean(NotificationSender.class);
                    assertThat(sender.send(notification(Channel.SMS)).providerMessageId()).isNull();
                    assertThat(sender.send(notification(Channel.EMAIL)).providerMessageId()).isNull();
                });
        assertThat(received).hasSize(2);
    }

    @Test
    void twilioIgnoresUnsafeSidValueIn2xxResponse(CapturedOutput output) {
        responseStatus = 201;
        responseBody = "{\"sid\": \"Marie Gagnon +15145550199\"}";
        runner.withPropertyValues(TWILIO)
                .withPropertyValues(
                        "app.notifications.twilio.base-url=" + baseUrl,
                        "app.api-public-base-url=https://api.creneaulibre.ca")
                .run(context -> {
                    DeliveryResult result = context.getBean(NotificationSender.class).send(notification(Channel.SMS));
                    assertThat(result.outcome()).isEqualTo(DeliveryResult.Outcome.SENT);
                    assertThat(result.providerMessageId()).isNull();
                });
        assertNothingLeaked(output);
    }

    private static OfferNotification notification(Channel channel) {
        return notification(channel, "Clinique Rosemont", "Nettoyage & détartrage");
    }

    private static OfferNotification notification(Channel channel, String clinicName, String serviceName) {
        return new OfferNotification(channel, channel == Channel.SMS ? "+15145550199" : "marie@example.com",
                CLAIM_URL, "Marie Gagnon", clinicName, serviceName,
                Instant.parse("2027-01-15T14:30:00Z"), Instant.parse("2027-01-15T12:30:00Z"), 7L,
                channel == Channel.SMS ? null : UNSUBSCRIBE_URL, channel == Channel.SMS ? null : ONE_CLICK_URL);
    }

    private static Map<String, String> form(String body) {
        return Arrays.stream(body.split("&")).map(pair -> pair.split("=", 2)).collect(Collectors.toMap(
                pair -> pair[0], pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
    }

    private static void assertNothingLeaked(CapturedOutput output) {
        assertThat(output).doesNotContain("twilio-secret", "re_secret", "+15145550199", "marie@example.com",
                "/claim/abc", "/unsubscribe/", "Marie Gagnon",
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
