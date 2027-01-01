package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.creneaulibre.backend.consent.InboundOptOut.Type;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.notification.DeliveryResult.Outcome;
import com.creneaulibre.backend.notification.HttpReply.State;
import com.creneaulibre.backend.notification.NotificationProperties.Resend;
import com.creneaulibre.backend.notification.NotificationProperties.Twilio;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.sun.net.httpserver.HttpServer;
import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.web.client.RestClient;

/**
 * Which failures are worth another attempt, from real HTTP calls to a local server. The rules come from the
 * documentation of the providers, cited in docs/decisions.md.
 */
class DeliveryClassificationTest {

    private enum Provider { TWILIO, RESEND, WEBHOOK }

    private final InboundOptOuts optOuts = mock();
    private final List<String> idempotencyKeys = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile String body = "{}";
    private volatile String retryAfter;
    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
            idempotencyKeys.add(key == null ? "none" : key);
            if (retryAfter != null) {
                exchange.getResponseHeaders().add("Retry-After", retryAfter);
            }
            byte[] response = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, response.length == 0 ? -1 : response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "200|{}|SENT|",
            "201|{\"code\": 21610}|SENT|",
            "400|{\"code\": 21211}|PERMANENT|TWILIO_21211",
            "400|{\"code\": 21614}|PERMANENT|TWILIO_21614",
            "400|{\"code\": 21610}|PERMANENT|TWILIO_21610",
            "400|<html>|PERMANENT|TWILIO_HTTP_400",
            // Could be a phone number: not stored.
            "400|{\"code\": 1514555019}|PERMANENT|TWILIO_HTTP_400",
            "302|{}|PERMANENT|TWILIO_HTTP_302",
            "401|{\"code\": 20003}|PERMANENT|TWILIO_20003",
            "403|{}|PERMANENT|TWILIO_HTTP_403",
            "404|{\"code\": 20404}|PERMANENT|TWILIO_20404",
            "422|{}|PERMANENT|TWILIO_HTTP_422",
            // Sending an SMS is not idempotent: https://www.twilio.com/docs/api/errors/20500
            "408|{}|AMBIGUOUS|TWILIO_HTTP_408_AMBIGUOUS",
            "429|{\"code\": 20429}|RETRYABLE|TWILIO_20429",
            "429|{}|RETRYABLE|TWILIO_HTTP_429",
            "503|{\"code\": 20429}|RETRYABLE|TWILIO_20429",
            "500|{\"code\": 20500}|AMBIGUOUS|TWILIO_HTTP_500_AMBIGUOUS",
            "500|{}|AMBIGUOUS|TWILIO_HTTP_500_AMBIGUOUS",
            "502|<html>|AMBIGUOUS|TWILIO_HTTP_502_AMBIGUOUS",
            "503|<html>|AMBIGUOUS|TWILIO_HTTP_503_AMBIGUOUS",
            "504|{\"message\": \"+15145550199\"}|AMBIGUOUS|TWILIO_HTTP_504_AMBIGUOUS"})
    void classifiesTheAnswersOfTwilio(int status, String body, Outcome outcome, String code) throws Exception {
        assertClassified(Provider.TWILIO, status, body, outcome, code);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "200|{\"id\": \"x\"}|SENT|",
            "400|{\"name\": \"validation_error\"}|PERMANENT|RESEND_VALIDATION_ERROR",
            "400|{\"name\": \"invalid_idempotency_key\"}|PERMANENT|RESEND_INVALID_IDEMPOTENCY_KEY",
            "401|{\"name\": \"missing_api_key\"}|PERMANENT|RESEND_MISSING_API_KEY",
            "403|{}|PERMANENT|RESEND_HTTP_403",
            "404|{\"name\": \"not_found\"}|PERMANENT|RESEND_NOT_FOUND",
            "422|{\"name\": \"missing_required_field\"}|PERMANENT|RESEND_MISSING_REQUIRED_FIELD",
            // A value that is not documented could quote the patient: not stored.
            "422|{\"name\": \"marie@example.com\"}|PERMANENT|RESEND_HTTP_422",
            "409|{\"name\": \"concurrent_idempotent_requests\"}|RETRYABLE|RESEND_CONCURRENT_IDEMPOTENT_REQUESTS",
            "409|{\"name\": \"resource_locked\"}|RETRYABLE|RESEND_RESOURCE_LOCKED",
            "409|{\"name\": \"invalid_idempotent_request\"}|PERMANENT|RESEND_INVALID_IDEMPOTENT_REQUEST",
            "409|{}|PERMANENT|RESEND_HTTP_409",
            "408|{}|RETRYABLE|RESEND_HTTP_408",
            "429|{\"name\": \"rate_limit_exceeded\"}|RETRYABLE|RESEND_RATE_LIMIT_EXCEEDED",
            "429|{\"type\": \"rate_limit_exceeded\"}|RETRYABLE|RESEND_RATE_LIMIT_EXCEEDED",
            "429|<html>|RETRYABLE|RESEND_HTTP_429",
            "429|{\"name\": \"daily_quota_exceeded\"}|PERMANENT|RESEND_DAILY_QUOTA_EXCEEDED",
            "429|{\"type\": \"daily_quota_exceeded\"}|PERMANENT|RESEND_DAILY_QUOTA_EXCEEDED",
            "429|{\"name\": \"monthly_quota_exceeded\"}|PERMANENT|RESEND_MONTHLY_QUOTA_EXCEEDED",
            "500|{}|RETRYABLE|RESEND_HTTP_500",
            "500|{\"name\": \"application_error\"}|RETRYABLE|RESEND_APPLICATION_ERROR",
            "503|{\"name\": \"service_unavailable\"}|RETRYABLE|RESEND_SERVICE_UNAVAILABLE"})
    void classifiesTheAnswersOfResend(int status, String body, Outcome outcome, String code) throws Exception {
        assertClassified(Provider.RESEND, status, body, outcome, code);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "204||SENT|", "302|{}|PERMANENT|WEBHOOK_HTTP_302", "400|{\"code\": 21610}|PERMANENT|WEBHOOK_HTTP_400",
            "408|{}|AMBIGUOUS|WEBHOOK_HTTP_408_AMBIGUOUS", "429|{}|RETRYABLE|WEBHOOK_HTTP_429",
            "500|{}|AMBIGUOUS|WEBHOOK_HTTP_500_AMBIGUOUS", "503|{}|AMBIGUOUS|WEBHOOK_HTTP_503_AMBIGUOUS"})
    void classifiesTheAnswersOfTheWebhook(int status, String body, Outcome outcome, String code) throws Exception {
        assertClassified(Provider.WEBHOOK, status, body == null ? "" : body, outcome, code);
    }

    @ParameterizedTest
    @EnumSource(Provider.class)
    void keepsTheRetryAfterOfTheProvider(Provider provider) throws Exception {
        status = 429;
        retryAfter = "42";

        assertThat(send(provider, url()).retryAfter()).isEqualTo("42");
    }

    @Test
    void theRefusalOfAnUnsubscribedRecipientStillRecordsTheOptOut() throws Exception {
        status = 400;
        body = "{\"code\": 21610}";

        send(Provider.TWILIO, url());

        verify(optOuts).recordSms(Type.CARRIER_21610, "+15145550199", 7L);
    }

    /** Nothing can have been received: worth another attempt, even for an SMS. */
    @ParameterizedTest
    @EnumSource(Provider.class)
    void aRefusedConnectionIsRetryable(Provider provider) throws Exception {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        assertThat(send(provider, "http://localhost:" + closedPort))
                .isEqualTo(DeliveryResult.retryable(provider + "_CONNECTION_FAILED"));
    }

    /** As thrown by the HTTP client; injected, since some networks resolve any name. */
    @Test
    void tellsAFailureBeforeTheRequestFromALaterOne() {
        for (IOException before : List.of(new ConnectException("x"), new UnknownHostException("x"),
                new NoRouteToHostException("x"), new HttpConnectTimeoutException("x"), new SSLHandshakeException("x"),
                new IOException("x", new UnresolvedAddressException()))) {
            assertThat(replyTo(before).state()).as(before.toString()).isEqualTo(State.NOT_CONNECTED);
        }
        for (IOException later : List.of(new HttpTimeoutException("x"), new SocketTimeoutException("x"),
                new SSLException("x"), new SocketException("Connection reset"), new EOFException("x"),
                new IOException("x"))) {
            assertThat(replyTo(later).state()).as(later.toString()).isEqualTo(State.NO_ANSWER);
        }
    }

    private static HttpReply replyTo(IOException error) {
        RestClient client = RestClient.builder().requestFactory((url, method) -> {
            throw error;
        }).build();
        return NotificationHttp.send(client.post().uri("http://localhost/"), Channel.SMS, "Twilio");
    }

    /** An HTTPS call to a server that does not speak TLS: the request itself never leaves. */
    @Test
    void aFailedTlsHandshakeIsNeverTakenForADelivery() throws Exception {
        DeliveryResult result = send(Provider.RESEND, url().replace("http:", "https:"));

        assertThat(result.outcome()).isEqualTo(Outcome.RETRYABLE);
    }

    /** The request was received, perhaps processed: only Resend recognizes a second one. */
    @ParameterizedTest
    @CsvSource({"TWILIO, false, AMBIGUOUS, TWILIO_READ_TIMEOUT_AMBIGUOUS",
            "TWILIO, true, AMBIGUOUS, TWILIO_READ_TIMEOUT_AMBIGUOUS",
            "RESEND, false, RETRYABLE, RESEND_READ_TIMEOUT", "RESEND, true, RETRYABLE, RESEND_READ_TIMEOUT",
            "WEBHOOK, false, AMBIGUOUS, WEBHOOK_READ_TIMEOUT_AMBIGUOUS",
            "WEBHOOK, true, AMBIGUOUS, WEBHOOK_READ_TIMEOUT_AMBIGUOUS"})
    void aProviderThatDoesNotAnswer(Provider provider, boolean closesTheConnection, Outcome outcome, String code)
            throws Exception {
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        try (ServerSocket silent = new ServerSocket(0, 10, InetAddress.getLoopbackAddress())) {
            Thread.ofVirtual().start(() -> {
                try {
                    while (true) {
                        Socket socket = silent.accept();
                        accepted.add(socket);
                        // At least the beginning of the request is received.
                        socket.getInputStream().read(new byte[1024]);
                        if (closesTheConnection) {
                            socket.close();
                        }
                    }
                } catch (IOException e) {
                    // The test is over.
                }
            });

            DeliveryResult result = send(provider, "http://localhost:" + silent.getLocalPort());

            assertThat(result.outcome()).isEqualTo(outcome);
            assertThat(result.errorCode()).isEqualTo(code);
            assertThat(accepted).as("a single request, even from the HTTP client itself").hasSize(1);
        } finally {
            for (Socket socket : accepted) {
                socket.close();
            }
        }
    }

    /** The gate holds the locks of the patient during the call: an answer that never ends must not hold them forever. */
    @ParameterizedTest
    @CsvSource({"TWILIO, 201", "TWILIO, 400", "RESEND, 200", "RESEND, 400", "WEBHOOK, 200", "WEBHOOK, 400"})
    void anAnswerThatNeverEndsIsCutAtTheTimeout(Provider provider, int status) throws Exception {
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        try (ServerSocket endless = new ServerSocket(0, 10, InetAddress.getLoopbackAddress())) {
            Thread.ofVirtual().start(() -> {
                try {
                    Socket socket = endless.accept();
                    accepted.add(socket);
                    socket.getInputStream().read(new byte[1024]);
                    socket.getOutputStream().write(("HTTP/1.1 " + status + " X\r\nContent-Length: 100000\r\n\r\n{")
                            .getBytes(StandardCharsets.US_ASCII));
                    while (true) {
                        // Each byte arrives before any timeout on the next one.
                        socket.getOutputStream().write(' ');
                        Thread.sleep(50);
                    }
                } catch (IOException | InterruptedException e) {
                    // Cut by the client, or the test is over.
                }
            });

            assertTimeoutPreemptively(Duration.ofSeconds(4),
                    () -> send(provider, "http://localhost:" + endless.getLocalPort()));
        } finally {
            for (Socket socket : accepted) {
                socket.close();
            }
        }
    }

    /** From its documentation only: the key is sent to the webhook too, but nothing proves that it uses it. */
    @Test
    void onlyResendDeduplicatesTheRetries() {
        Twilio twilio = new Twilio("AC123", "secret", "+15005550006", url(), "");
        RestClient client = RestClient.create();
        NotificationSender sms = new TwilioSmsNotificationSender(client, URI.create(url()), twilio, optOuts, mock());
        NotificationSender webhook = new WebhookNotificationSender(client, URI.create(url()));
        NotificationSender resend = new ResendEmailNotificationSender(
                client, URI.create(url()), new Resend("re", "o@example.com", url()));

        for (Channel channel : Channel.values()) {
            assertThat(sms.deduplicatesRetries(channel)).isFalse();
            assertThat(webhook.deduplicatesRetries(channel)).isFalse();
            assertThat(new LogNotificationSender().deduplicatesRetries(channel)).isFalse();
            assertThat(resend.deduplicatesRetries(channel)).isTrue();
        }
        NotificationSender both = new RoutingNotificationSender(sms, resend);
        assertThat(both.deduplicatesRetries(Channel.SMS)).isFalse();
        assertThat(both.deduplicatesRetries(Channel.EMAIL)).isTrue();
        assertThat(new RoutingNotificationSender(sms, webhook).deduplicatesRetries(Channel.EMAIL)).isFalse();
    }

    @Test
    void sendsTheIdempotencyKeyToResend() throws Exception {
        send(Provider.RESEND, url(), "outbox-7-1");
        send(Provider.RESEND, url(), null);

        assertThat(idempotencyKeys).containsExactly("outbox-7-1", "none");
    }

    private void assertClassified(Provider provider, int status, String body, Outcome outcome, String code)
            throws Exception {
        this.status = status;
        this.body = body;

        DeliveryResult result = send(provider, url());

        assertThat(result.outcome()).isEqualTo(outcome);
        assertThat(result.errorCode()).isEqualTo(code);
    }

    private String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    private DeliveryResult send(Provider provider, String url) throws Exception {
        return send(provider, url, null);
    }

    private DeliveryResult send(Provider provider, String url, String idempotencyKey) throws Exception {
        RestClient client = NotificationHttp.client(
                RestClient.builder(), Duration.ofSeconds(2), Duration.ofMillis(500));
        URI base = new URI(url);
        NotificationSender sender = switch (provider) {
            case TWILIO -> new TwilioSmsNotificationSender(
                    client, base, new Twilio("AC123", "secret", "+15005550006", url, ""), optOuts, mock());
            case RESEND -> new ResendEmailNotificationSender(client, base, new Resend("re", "o@example.com", url));
            case WEBHOOK -> new WebhookNotificationSender(client, base);
        };
        boolean sms = provider != Provider.RESEND;
        return sender.send(new OfferNotification(sms ? Channel.SMS : Channel.EMAIL,
                sms ? "+15145550199" : "marie@example.com", "http://localhost:3000/claim/abc", "Marie",
                "Clinique Rosemont", "Nettoyage", Instant.parse("2027-01-15T14:30:00Z"),
                Instant.parse("2027-01-15T12:30:00Z"), 7L, sms ? null : "http://localhost:3000/unsubscribe/def",
                sms ? null : "http://localhost:8080/api/public/unsubscribe/def", idempotencyKey));
    }
}
