package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.MutableClock;
import com.creneaulibre.backend.notification.NotificationRetryJob;
import com.creneaulibre.backend.notification.TwilioSignatures;
import com.creneaulibre.backend.service.OfferExpirationService;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.util.StringUtils;

/**
 * Outbox and retries, from the cancellation of a slot to the HTTP requests received by local stand-ins for Twilio and
 * Resend, with the real senders and a clock that the test moves. The job is called directly: NotificationRetrySchedulingTest
 * covers its scheduling.
 */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {"app.notification.retry.jitter-factor=0", "app.notifications.read-timeout=400ms"})
class NotificationRetryTest extends ApiTestSupport {

    private static final String PHONE = "+15145550101";
    private static final String EMAIL = "marie.gagnon@example.com";

    private record Request(String provider, String idempotencyKey) {
    }

    private record Response(int status, String body, String retryAfter, Duration delay) {
        static Response of(int status) {
            return new Response(status, "{}", null, Duration.ZERO);
        }
    }

    private static final MutableClock CLOCK = new MutableClock(NOW);
    private static final List<Request> REQUESTS = new CopyOnWriteArrayList<>();
    /** Then 201. */
    private static final Queue<Response> RESPONSES = new ConcurrentLinkedQueue<>();
    private static volatile TaskExecutor delegate;
    private static HttpServer server;
    private static ExecutorService serverThreads;

    @TestBean(name = "fixedClock")
    private Clock clock;

    static Clock clock() {
        return CLOCK;
    }

    /** Synchronous by default. */
    @TestBean(name = "notificationExecutor")
    private TaskExecutor executor;

    static TaskExecutor executor() {
        return task -> delegate.execute(task);
    }

    @DynamicPropertySource
    static void providers(DynamicPropertyRegistry registry) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            REQUESTS.add(new Request(exchange.getRequestURI().getPath().equals("/emails") ? "RESEND" : "TWILIO",
                    exchange.getRequestHeaders().getFirst("Idempotency-Key")));
            Response response = RESPONSES.poll();
            if (response == null) {
                response = Response.of(201);
            }
            try {
                Thread.sleep(response.delay());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (response.retryAfter() != null) {
                exchange.getResponseHeaders().add("Retry-After", response.retryAfter());
            }
            byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(response.status(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        String url = "http://localhost:" + server.getAddress().getPort();
        registry.add("app.notifications.twilio.account-sid", () -> "AC123");
        registry.add("app.notifications.twilio.auth-token", () -> "twilio-secret");
        registry.add("app.notifications.twilio.from-number", () -> "+15005550006");
        registry.add("app.notifications.twilio.base-url", () -> url);
        registry.add("app.notifications.resend.api-key", () -> "re_secret");
        registry.add("app.notifications.resend.from-email", () -> "offres@example.com");
        registry.add("app.notifications.resend.base-url", () -> url);
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
        serverThreads.shutdownNow();
    }

    @Autowired
    private NotificationRetryJob job;

    @Autowired
    private OfferExpirationService expiration;

    @Autowired
    private JdbcTemplate jdbc;

    private Session clinic;

    @BeforeEach
    void registerClinic() throws Exception {
        CLOCK.set(NOW);
        delegate = Runnable::run;
        REQUESTS.clear();
        RESPONSES.clear();
        clinic = register("Clinique Rosemont", "admin@rosemont.ca");
    }

    // The outbox

    @Test
    void aMessageSentAtOnceIsNotSentAgain() throws Exception {
        offer("BOTH");

        assertThat(REQUESTS).extracting(Request::provider).containsExactly("RESEND", "TWILIO");
        assertThat(rows()).containsExactly("EMAIL SENT 1 null", "SMS SENT 1 null");
        CLOCK.advance(Duration.ofMinutes(5));
        job.dispatchDue();
        assertThat(REQUESTS).hasSize(2);
    }

    @Test
    void theDatabaseRefusesASecondMessageForTheSameOfferAndChannel() throws Exception {
        offer("SMS");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO notification_outbox (offer_id, clinic_id, channel, status, next_attempt_at)
                SELECT offer_id, clinic_id, channel, 'PENDING', next_attempt_at FROM notification_outbox"""))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** As after a restart: the tasks of the executor are gone, and only the database is left. */
    @Test
    void aMessageThatNeverLeftIsSentByTheJob() throws Exception {
        delegate = task -> { };
        offer("BOTH");
        assertThat(REQUESTS).isEmpty();
        assertThat(rows()).containsExactly("EMAIL PENDING 0 null", "SMS PENDING 0 null");

        delegate = Runnable::run;
        job.dispatchDue();

        assertThat(REQUESTS).hasSize(2);
        assertThat(rows()).containsExactly("EMAIL SENT 1 null", "SMS SENT 1 null");
    }

    /** The application stopped after the claim, before the message was handed to the provider. */
    @ParameterizedTest
    @ValueSource(strings = {"EMAIL", "SMS"})
    void anOrphanedClaimIsTakenOverOnceItsLeaseIsOver(String channel) throws Exception {
        delegate = task -> { };
        offer(channel);
        delegate = Runnable::run;
        setClaimedUntil(NOW.plusSeconds(60));

        for (int seconds : new int[] {0, 60}) {
            CLOCK.set(NOW.plusSeconds(seconds));
            job.dispatchDue();
            assertThat(REQUESTS).isEmpty();
        }
        CLOCK.set(NOW.plusSeconds(61));
        job.dispatchDue();

        assertThat(REQUESTS).hasSize(1);
        assertThat(rows()).containsExactly(channel + " SENT 1 null");
    }

    /** The application stopped during the call to the provider: nobody knows whether the message left. */
    @Test
    void aMessageInterruptedDuringTheCallIsOnlySentAgainIfTheProviderRecognizesIt(CapturedOutput output)
            throws Exception {
        delegate = task -> { };
        offer("BOTH");
        delegate = Runnable::run;
        jdbc.update("UPDATE notification_outbox SET attempt_count = 1, last_error_code = 'SEND_STARTED'");
        setClaimedUntil(NOW.minusSeconds(1));

        job.dispatchDue();

        assertThat(REQUESTS).extracting(Request::provider).containsExactly("RESEND");
        assertThat(rows()).containsExactly("EMAIL SENT 2 null", "SMS FAILED 1 SEND_INTERRUPTED_AMBIGUOUS");
        assertDeliveryFailureLogged(output, "SMS", 1, "SEND_INTERRUPTED_AMBIGUOUS");
    }

    /** A message that stops the application each time must not do it forever. */
    @Test
    void interruptedAttemptsAreCountedToo() throws Exception {
        delegate = task -> { };
        offer("EMAIL");
        delegate = Runnable::run;
        jdbc.update("UPDATE notification_outbox SET attempt_count = 5, last_error_code = 'SEND_STARTED'");
        setClaimedUntil(NOW.minusSeconds(1));

        job.dispatchDue();

        assertThat(REQUESTS).isEmpty();
        assertThat(rows()).containsExactly("EMAIL FAILED 5 SEND_INTERRUPTED");
    }

    @Test
    void onlyOneOfManyConcurrentDispatchesSends() throws Exception {
        delegate = task -> { };
        offer("SMS");
        ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
        delegate = tasks::add;
        for (int i = 0; i < 12; i++) {
            job.dispatchDue();
        }
        assertThat(tasks).hasSize(12);
        // Slow enough for the others to try meanwhile.
        RESPONSES.add(new Response(201, "{}", null, Duration.ofMillis(200)));

        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(12)) {
            List<Future<?>> results = new ArrayList<>();
            for (Runnable task : tasks) {
                results.add(pool.submit((Callable<Void>) () -> {
                    start.await();
                    task.run();
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> result : results) {
                result.get();
            }
        }

        assertThat(REQUESTS).hasSize(1);
        assertThat(rows()).containsExactly("SMS SENT 1 null");
    }

    /** The queue of the executor is full: everything stays in the outbox, and the job does not insist. */
    @Test
    void aRefusedTaskWaitsForTheNextRun() throws Exception {
        delegate = task -> { };
        offer("BOTH");
        List<Runnable> submitted = new ArrayList<>();
        delegate = task -> {
            submitted.add(task);
            throw new TaskRejectedException("full");
        };

        job.dispatchDue();
        assertThat(submitted).hasSize(1);
        assertThat(rows()).containsExactly("EMAIL PENDING 0 null", "SMS PENDING 0 null");

        delegate = Runnable::run;
        job.dispatchDue();
        assertThat(rows()).containsExactly("EMAIL SENT 1 null", "SMS SENT 1 null");
    }

    // Retries

    @Test
    void aTransientFailureIsRetriedAfterTheBackoff() throws Exception {
        RESPONSES.addAll(List.of(new Response(429, "{\"code\": 20429}", null, Duration.ZERO), Response.of(429)));
        offer("SMS");
        assertThat(rows()).containsExactly("SMS PENDING 1 TWILIO_20429");

        CLOCK.set(NOW.plusSeconds(29));
        job.dispatchDue();
        assertThat(REQUESTS).hasSize(1);

        CLOCK.set(NOW.plusSeconds(30));
        job.dispatchDue();
        assertThat(rows()).containsExactly("SMS PENDING 2 TWILIO_HTTP_429");

        CLOCK.set(NOW.plusSeconds(89));
        job.dispatchDue();
        assertThat(REQUESTS).hasSize(2);

        CLOCK.set(NOW.plusSeconds(90));
        job.dispatchDue();
        assertThat(REQUESTS).hasSize(3);
        assertThat(rows()).containsExactly("SMS SENT 3 null");
    }

    /** Resend sends only once what has the same key, even if the first answer was lost. */
    @Test
    void theAttemptsOfAnEmailHaveTheSameIdempotencyKey() throws Exception {
        RESPONSES.add(new Response(200, "{}", null, Duration.ofSeconds(1)));
        RESPONSES.add(Response.of(500));
        offer("EMAIL");
        assertThat(rows()).containsExactly("EMAIL PENDING 1 RESEND_READ_TIMEOUT");
        CLOCK.set(NOW.plusSeconds(30));
        job.dispatchDue();
        CLOCK.set(NOW.plusSeconds(90));
        job.dispatchDue();
        assertThat(rows()).containsExactly("EMAIL SENT 3 null");
        offer("EMAIL");

        assertThat(REQUESTS).hasSize(4);
        List<String> keys = REQUESTS.stream().map(Request::idempotencyKey).toList();
        assertThat(keys.subList(0, 3)).containsOnly(keys.getFirst());
        assertThat(keys.getFirst()).startsWith("outbox-").hasSizeLessThanOrEqualTo(256);
        assertThat(keys.getLast()).startsWith("outbox-").isNotEqualTo(keys.getFirst());
    }

    @Test
    void givesUpLoudlyAfterTheLastAttempt(CapturedOutput output) throws Exception {
        for (int i = 0; i < 10; i++) {
            RESPONSES.add(Response.of(429));
        }
        offer("SMS");
        for (int minute = 0; minute < 29; minute++) {
            CLOCK.advance(Duration.ofMinutes(1));
            job.dispatchDue();
        }

        assertThat(REQUESTS).hasSize(5);
        assertThat(rows()).containsExactly("SMS FAILED 5 TWILIO_HTTP_429");
        assertDeliveryFailureLogged(output, "SMS", 5, "TWILIO_HTTP_429");
    }

    @Test
    void aPermanentFailureIsNotRetried(CapturedOutput output) throws Exception {
        RESPONSES.add(new Response(400, "{\"code\": 21211, \"message\": \"" + PHONE + "\"}", null, Duration.ZERO));
        offer("SMS");
        retryForAnHour();

        assertThat(REQUESTS).hasSize(1);
        assertThat(rows()).containsExactly("SMS FAILED 1 TWILIO_21211");
        assertDeliveryFailureLogged(output, "SMS", 1, "TWILIO_21211");
    }

    /** Twilio has no idempotency key: the patient could receive the SMS twice. */
    @Test
    void anSmsWithoutAnAnswerIsNotSentAgain(CapturedOutput output) throws Exception {
        RESPONSES.add(new Response(201, "{}", null, Duration.ofSeconds(1)));
        offer("SMS");
        retryForAnHour();

        assertThat(REQUESTS).hasSize(1);
        assertThat(rows()).containsExactly("SMS FAILED 1 TWILIO_READ_TIMEOUT_AMBIGUOUS");
        assertDeliveryFailureLogged(output, "SMS", 1, "TWILIO_READ_TIMEOUT_AMBIGUOUS");
        assertThat(output).contains("may have been delivered");
    }

    /** Same after these statuses (https://www.twilio.com/docs/api/errors/20500), unlike for Resend and its key. */
    @ParameterizedTest
    @ValueSource(ints = {408, 500, 502, 503, 504})
    void anAmbiguousAnswerIsOnlyRetriedByEmail(int status, CapturedOutput output) throws Exception {
        RESPONSES.addAll(List.of(Response.of(status),
                new Response(status, "{\"code\": 20500, \"message\": \"" + PHONE + "\"}", "1", Duration.ZERO)));
        offer("BOTH");
        retryForAnHour();

        assertThat(REQUESTS).extracting(Request::provider).containsExactly("RESEND", "TWILIO", "RESEND");
        String code = "TWILIO_HTTP_" + status + "_AMBIGUOUS";
        assertThat(rows()).containsExactly("EMAIL SENT 2 null", "SMS FAILED 1 " + code);
        assertDeliveryFailureLogged(output, "SMS", 1, code);
    }

    @Test
    void waitsAsLongAsTheProviderAsks() throws Exception {
        RESPONSES.add(new Response(429, "{\"name\": \"rate_limit_exceeded\"}", "120", Duration.ZERO));
        offer("EMAIL");

        CLOCK.set(NOW.plusSeconds(119));
        job.dispatchDue();
        assertThat(REQUESTS).hasSize(1);
        CLOCK.set(NOW.plusSeconds(120));
        job.dispatchDue();
        assertThat(REQUESTS).hasSize(2);
    }

    /** At or after the deadline of the offer, or the start of the slot if it comes first. */
    @ParameterizedTest
    @CsvSource({"slot_offers, expires_at", "slots, starts_at"})
    void givesUpWhenTheNextAttemptWouldComeTooLate(String table, String column, CapturedOutput output)
            throws Exception {
        delegate = task -> { };
        offer("EMAIL");
        delegate = Runnable::run;
        jdbc.update("UPDATE " + table + " SET " + column + " = '2027-01-15 12:00:30'");
        RESPONSES.add(Response.of(503));

        job.dispatchDue();

        assertThat(rows()).containsExactly("EMAIL FAILED 1 RESEND_HTTP_503");
        assertDeliveryFailureLogged(output, "EMAIL", 1, "RESEND_HTTP_503");
    }

    // Checks before each attempt

    private enum Event {
        SLOT_CLAIMED("OFFER_NOT_PENDING"), OFFER_MARKED_EXPIRED("OFFER_EXPIRED"), OFFER_EXPIRED("OFFER_EXPIRED"),
        SLOT_NOT_OPEN("SLOT_NOT_OPEN"), SLOT_STARTED("SLOT_STARTED"), OPTED_OUT("OPTED_OUT"),
        CONSENT_REMOVED("CONSENT_MISSING"), CONTACT_REMOVED("INVALID_CONTACT");

        private final String code;

        Event(String code) {
            this.code = code;
        }

        /** The patient was not told in time: a failure, unlike a message that became useless. */
        private boolean isFailure() {
            return code.equals("OFFER_EXPIRED");
        }

        private String[] rows(int attempts) {
            String status = (isFailure() ? " FAILED " : " CANCELLED ") + attempts + " ";
            // No SMS was accepted before the STOP: no clinic may be told that the patient replied it.
            return new String[] {"EMAIL" + status + code, "SMS" + status + (this == OPTED_OUT ? "SMS_UNAVAILABLE" : code)};
        }
    }

    /** Between the first attempt, which failed, and the second one. */
    @ParameterizedTest
    @EnumSource(Event.class)
    void nothingIsSentAgainOnceItIsNoLongerWanted(Event event, CapturedOutput output) throws Exception {
        RESPONSES.addAll(List.of(Response.of(503), Response.of(429)));
        long slot = offer("BOTH");
        assertThat(REQUESTS).hasSize(2);
        CLOCK.set(NOW.plusSeconds(30));
        happens(event, slot);

        job.dispatchDue();
        retryForAnHour();

        assertThat(REQUESTS).hasSize(2);
        assertThat(rows()).containsExactly(event.rows(1));
        assertThat(StringUtils.countOccurrencesOf(output.getAll(), "NOTIFICATION_DELIVERY_FAILED"))
                .isEqualTo(event.isFailure() ? 2 : 0);
    }

    /** Same before the first attempt, when the message waited in the queue. */
    @ParameterizedTest
    @EnumSource(Event.class)
    void nothingIsSentIfItIsNoLongerWanted(Event event) throws Exception {
        List<Runnable> queued = new ArrayList<>();
        delegate = queued::add;
        long slot = offer("BOTH");
        happens(event, slot);

        queued.forEach(Runnable::run);

        assertThat(REQUESTS).isEmpty();
        assertThat(rows()).containsExactly(event.rows(0));
    }

    private void happens(Event event, long slot) throws Exception {
        switch (event) {
            case SLOT_CLAIMED -> postAs(null, "/api/public/offers/" + jdbc.queryForObject(
                    "SELECT token FROM slot_offers", String.class) + "/claim", null).andExpect(status().isOk());
            case OFFER_MARKED_EXPIRED -> {
                jdbc.update("UPDATE slot_offers SET expires_at = '2027-01-15 12:00:00'");
                expiration.expireDue();
            }
            case OFFER_EXPIRED -> jdbc.update("UPDATE slot_offers SET expires_at = '2027-01-15 12:00:00'");
            case SLOT_NOT_OPEN -> jdbc.update("UPDATE slots SET status = 'BOOKED' WHERE id = ?", slot);
            case SLOT_STARTED -> jdbc.update("UPDATE slots SET starts_at = '2027-01-15 12:00:00'");
            case OPTED_OUT -> {
                stop();
                postAs(null, "/api/public/unsubscribe/" + jdbc.queryForObject(
                        "SELECT unsubscribe_token FROM waitlist_entries", String.class), null)
                        .andExpect(status().isOk());
            }
            case CONSENT_REMOVED -> jdbc.update(
                    "UPDATE waitlist_entries SET sms_consent_at = NULL, email_consent_at = NULL");
            case CONTACT_REMOVED -> jdbc.update(
                    "UPDATE waitlist_entries SET patient_phone = NULL, patient_email = NULL");
        }
    }

    /** A STOP says nothing about the emails. */
    @Test
    void anOptOutOnlyCancelsItsChannel() throws Exception {
        RESPONSES.addAll(List.of(Response.of(503), Response.of(429)));
        offer("BOTH");
        stop();

        CLOCK.set(NOW.plusSeconds(30));
        job.dispatchDue();

        assertThat(REQUESTS).extracting(Request::provider).containsExactly("RESEND", "TWILIO", "RESEND");
        assertThat(rows()).containsExactly("EMAIL SENT 2 null", "SMS CANCELLED 1 SMS_UNAVAILABLE");
    }

    @Test
    void aRefusalOfTwilioAfterAStopRecordsTheOptOutAndIsNotRetried() throws Exception {
        RESPONSES.add(new Response(400, "{\"code\": 21610}", null, Duration.ZERO));
        offer("SMS");
        retryForAnHour();

        assertThat(REQUESTS).hasSize(1);
        assertThat(rows()).containsExactly("SMS FAILED 1 TWILIO_21610");
        applyOptOuts();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM waitlist_entries WHERE sms_opted_out_at IS NOT NULL", Integer.class)).isEqualTo(1);
    }

    /** The clinic of the row, of the slot and of the patient must be the same one. */
    @ParameterizedTest
    @CsvSource({"notification_outbox", "slots", "waitlist_entries"})
    void neverSendsAcrossClinics(String table, CapturedOutput output) throws Exception {
        delegate = task -> { };
        offer("BOTH");
        delegate = Runnable::run;
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        jdbc.update("UPDATE " + table + " SET clinic_id = ?", other.clinicId());

        job.dispatchDue();

        assertThat(REQUESTS).isEmpty();
        assertThat(rows()).containsExactly("EMAIL CANCELLED 0 CLINIC_MISMATCH", "SMS CANCELLED 0 CLINIC_MISMATCH");
        assertThat(output.getOut().lines().filter(line -> line.contains("CLINIC_MISMATCH")))
                .hasSize(2).allMatch(line -> line.contains("ERROR"));
    }

    private void retryForAnHour() {
        for (int i = 0; i < 60; i++) {
            CLOCK.advance(Duration.ofMinutes(1));
            job.dispatchDue();
        }
    }

    /** One line, with the safe fields only. */
    private void assertDeliveryFailureLogged(CapturedOutput output, String channel, int attempts, String code) {
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT id, offer_id, clinic_id FROM notification_outbox WHERE channel = ?", channel);
        assertThat(output.getOut().lines().filter(line -> line.contains("NOTIFICATION_DELIVERY_FAILED")))
                .singleElement().asString().contains("ERROR", "outboxId=" + row.get("id") + " ",
                        "offerId=" + row.get("offer_id") + " ", "clinicId=" + row.get("clinic_id") + " ",
                        "channel=" + channel + " ", "attemptCount=" + attempts + " ", "errorCode=" + code);
        assertThat(output).doesNotContain(PHONE, EMAIL, "Marie", "/claim/",
                jdbc.queryForObject("SELECT token FROM slot_offers", String.class),
                jdbc.queryForObject("SELECT unsubscribe_token FROM waitlist_entries", String.class));
    }

    /** "channel status attempts code", by order of creation. */
    private List<String> rows() {
        return jdbc.query("SELECT channel, status, attempt_count, last_error_code FROM notification_outbox ORDER BY id",
                (rs, row) -> String.join(" ", rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)));
    }

    private void setClaimedUntil(Instant instant) {
        jdbc.update("UPDATE notification_outbox SET claimed_until = ?",
                LocalDateTime.ofInstant(instant, ZoneOffset.UTC));
    }

    /** A patient who waits alone is offered a slot. */
    private long offer(String channel) throws Exception {
        createdId(postAs(clinic.token(), clinic.path("/waitlist"), """
                {"serviceId": %d, "patientName": "Marie Gagnon", "patientEmail": "%s", "patientPhone": "%s",
                 "notifyChannel": "%s", "smsConsentAttested": true, "emailConsentAttested": true}
                """.formatted(clinic.serviceId(), EMAIL, PHONE, channel)));
        long slot = createdId(postAs(clinic.token(), clinic.path("/slots"),
                slotBody(clinic.serviceId(), "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));
        postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.offersSent").value(1));
        return slot;
    }

    /** Not applied to the entries: what is in the inbox must be enough. */
    private void stop() throws Exception {
        String path = "/api/webhooks/twilio/sms";
        mockMvc.perform(post(path).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("From", PHONE).param("Body", "STOP")
                .header("X-Twilio-Signature", TwilioSignatures.sign("twilio-secret", "http://localhost" + path,
                        Map.of("From", PHONE, "Body", "STOP")))).andExpect(status().isOk());
    }
}
