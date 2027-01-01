package com.creneaulibre.backend.notification;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.hibernate.TransactionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * A STOP, or the unsubscribe link, while all the connections of the real pool are taken, with the timeouts of
 * application.yml. Twilio does not repeat its request, and stops waiting after 15 seconds, as the frontend does.
 */
@IntegrationTest
@TestPropertySource(properties = "app.notifications.twilio.auth-token=" + StopUnderSaturationTest.TOKEN)
@ExtendWith(OutputCaptureExtension.class)
@Timeout(90)
class StopUnderSaturationTest {

    static final String TOKEN = "saturation-twilio-secret";
    private static final String PATH = "/api/webhooks/twilio/sms";
    private static final String PHONE = "+15145550101";
    private static final Duration TWILIO_TIMEOUT = Duration.ofSeconds(15);

    @MockitoBean
    private OpsAlertService alerts;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TestData data;

    @Autowired
    private WaitlistEntryRepository entries;

    /** The real one, except in the tests that make it fail. */
    @MockitoSpyBean
    private JdbcTemplate jdbc;

    @Autowired
    private OptOutInboxJob job;

    @Autowired
    private DataSource dataSource;

    private final List<Connection> taken = new ArrayList<>();

    private record Answer(MockHttpServletResponse response, Duration time) {

        int status() {
            return response.getStatus();
        }
    }

    @BeforeEach
    void createEntry() {
        data.clear();
        Slot slot = data.slot(SlotStatus.OPEN);
        entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), "Zephira Quintelon",
                "zephira@example.test", PHONE, NotifyChannel.SMS, NOW));
    }

    @AfterEach
    void release() throws Exception {
        releaseConnections();
        data.clear();
    }

    @Test
    void aStopIsRecordedOnceAConnectionIsFree(CapturedOutput output) throws Exception {
        takeAllTheConnections();
        CompletableFuture<Answer> stop = CompletableFuture.supplyAsync(this::stop);
        // Longer than one attempt to get a connection: without another one, the STOP would be lost.
        long oneAttempt = hikari().getConnectionTimeout();
        Thread.sleep(oneAttempt + 1_000);
        assertThat(stop).isNotDone();

        releaseConnections();

        Answer answer = stop.get(20, TimeUnit.SECONDS);
        assertThat(answer.status()).isEqualTo(200);
        assertThat(answer.time()).isBetween(Duration.ofMillis(oneAttempt), TWILIO_TIMEOUT);
        assertThat(optedOut()).isEqualTo(1);
        assertThat(output).doesNotContain("STOP_NOT_RECORDED");
        verify(alerts, never()).recordFailure(any(), any());
    }

    @Test
    void aStopThatCannotBeRecordedIsReportedWithoutPatientData(CapturedOutput output) throws Exception {
        takeAllTheConnections();

        Answer answer = CompletableFuture.supplyAsync(this::stop).get(40, TimeUnit.SECONDS);

        assertBusy(answer);
        assertThat(answer.time()).isLessThan(Duration.ofSeconds(12));
        releaseConnections();
        assertThat(optedOut()).isZero();
        assertThat(output.getOut().lines().filter(line -> line.contains("STOP_NOT_RECORDED")))
                .singleElement().asString().contains("ERROR");
        assertThat(output).doesNotContain(PHONE, "5145550101", "5550101", "Zephira", "Quintelon",
                "zephira@example.test", TOKEN);
        verify(alerts).recordFailure(Channel.SMS, "STOP_NOT_RECORDED");
        verifyNoMoreInteractions(alerts);
    }

    /**
     * The worst case, each step after the other: no connection, then statements that reach their timeout, then no
     * connection again, for ever. Each wait alone would be acceptable: together, they must still end before Twilio gives up.
     */
    @Test
    void theStepsOfAStopShareASingleDeadline(CapturedOutput output) throws Exception {
        insertFails(() -> {
            Thread.sleep(1_000);
            return new QueryTimeoutException("planted");
        });
        takeAllTheConnections();
        CompletableFuture<Answer> stop = CompletableFuture.supplyAsync(this::stop);
        Thread.sleep(hikari().getConnectionTimeout() + 1_000);
        releaseConnections();
        Thread.sleep(3_500);
        assertThat(stop).isNotDone();
        // The last one apart: the STOP may be using it.
        for (int i = 1; i < hikari().getMaximumPoolSize(); i++) {
            taken.add(dataSource.getConnection());
        }
        CompletableFuture<Connection> last = CompletableFuture.supplyAsync(this::connection);

        Answer answer = stop.get(70, TimeUnit.SECONDS);

        taken.add(last.get(5, TimeUnit.SECONDS));
        assertBusy(answer);
        // 11 seconds, and 1 for the statement of the last attempt (and 1 if the pool finds a dead connection, not here):
        // see OptOutDeadline.
        assertThat(answer.time()).isBetween(Duration.ofSeconds(7), Duration.ofSeconds(13));
        releaseConnections();
        assertThat(optedOut()).isZero();
        assertThat(output.getOut().lines().filter(line -> line.contains("STOP_NOT_RECORDED"))).hasSize(1);
        verify(alerts).recordFailure(Channel.SMS, "STOP_NOT_RECORDED");
    }

    static Stream<RuntimeException> aDatabaseThatStaysTooBusyIsAnsweredAsBusy() {
        return Stream.of(new CannotAcquireLockException("planted"),
                new JpaSystemException(new TransactionException("transaction timeout expired")));
    }

    /** Neither 409, which GlobalExceptionHandler gives to a conflict, nor 500, which it gives to a JpaSystemException. */
    @ParameterizedTest
    @MethodSource
    void aDatabaseThatStaysTooBusyIsAnsweredAsBusy(RuntimeException failure, CapturedOutput output) throws Exception {
        insertFails(() -> failure);

        assertBusy(stop());
        assertBusy(unsubscribe(unsubscribeToken()));

        assertThat(output.getOut().lines().filter(line -> line.contains("_NOT_RECORDED"))).hasSize(2)
                .allMatch(line -> line.contains("ERROR"));
        verify(alerts).recordFailure(Channel.SMS, "STOP_NOT_RECORDED");
        verify(alerts).recordFailure(Channel.EMAIL, "UNSUBSCRIBE_NOT_RECORDED");
    }

    static Stream<RuntimeException> aDatabaseThatRefusesTheOptOutIsAnsweredAsBusy() {
        SQLException refused = new SQLException("Refused: " + PHONE, "42S02", 1146);
        return Stream.of(new BadSqlGrammarException("x", "INSERT", refused),
                new DataIntegrityViolationException("Refused: " + PHONE, refused),
                new UncategorizedSQLException("x", "INSERT", refused),
                new JpaSystemException(new IllegalStateException("Refused: " + PHONE, refused)));
    }

    /**
     * A failure that another attempt would not repair, such as a missing table or a full disk. Neither 409 nor 500: Twilio
     * and the patient must see that the opt-out is not recorded, and can ask again.
     */
    @ParameterizedTest
    @MethodSource
    void aDatabaseThatRefusesTheOptOutIsAnsweredAsBusy(RuntimeException failure, CapturedOutput output)
            throws Exception {
        insertFails(() -> failure);

        Answer stop = stop();
        Answer unsubscription = unsubscribe(unsubscribeToken());

        assertBusy(stop);
        assertBusy(unsubscription);
        assertThat(stop.time()).as("not tried again").isLessThan(Duration.ofSeconds(3));
        String type = failure.getClass().getSimpleName();
        assertThat(output.getOut().lines().filter(line -> line.contains("_NOT_RECORDED"))).hasSize(2)
                .allMatch(line -> line.contains("ERROR") && line.contains(type));
        assertThat(output).doesNotContain(PHONE, "5550101", "zephira@example.test", "Refused");
        verify(alerts).recordFailure(Channel.SMS, "STOP_NOT_RECORDED");
        verify(alerts).recordFailure(Channel.EMAIL, "UNSUBSCRIBE_NOT_RECORDED");
    }

    /** Same answer, but no alert: this patient only keeps receiving nothing. */
    @Test
    void aStartThatCannotBeRecordedIsAnsweredAsBusyWithoutAnAlert() throws Exception {
        insertFails(() -> new DataIntegrityViolationException("planted", new SQLException("planted", "22001", 1406)));

        assertBusy(reply("START"));

        verifyNoInteractions(alerts);
    }

    private void insertFails(Callable<RuntimeException> failure) {
        doAnswer(call -> {
            throw failure.call();
        }).when(jdbc).update(startsWith("INSERT INTO inbound_opt_outs"), any(Object[].class));
    }

    /** The search of the entry from the token comes first, and needs a connection as well. */
    @Test
    void anUnsubscriptionIsRecordedOnceAConnectionIsFree(CapturedOutput output) throws Exception {
        String token = unsubscribeToken();
        takeAllTheConnections();
        CompletableFuture<Answer> unsubscription = CompletableFuture.supplyAsync(() -> unsubscribe(token));
        Thread.sleep(hikari().getConnectionTimeout() + 1_000);
        assertThat(unsubscription).isNotDone();

        releaseConnections();

        Answer answer = unsubscription.get(20, TimeUnit.SECONDS);
        assertThat(answer.status()).isEqualTo(200);
        assertThat(answer.time()).isLessThan(TWILIO_TIMEOUT);
        assertThat(unsubscribed()).isEqualTo(1);
        assertThat(output).doesNotContain("UNSUBSCRIBE_NOT_RECORDED");
        verify(alerts, never()).recordFailure(any(), any());
    }

    @Test
    void anUnsubscriptionThatCannotBeRecordedIsReportedWithoutPatientData(CapturedOutput output) throws Exception {
        String token = unsubscribeToken();
        takeAllTheConnections();

        Answer answer = CompletableFuture.supplyAsync(() -> unsubscribe(token)).get(40, TimeUnit.SECONDS);

        assertBusy(answer);
        // Several attempts, before the frontend gives up.
        assertThat(answer.time()).isBetween(Duration.ofMillis(2 * hikari().getConnectionTimeout()),
                Duration.ofSeconds(14));
        releaseConnections();
        assertThat(unsubscribed()).isZero();
        assertThat(output.getOut().lines().filter(line -> line.contains("UNSUBSCRIBE_NOT_RECORDED")))
                .singleElement().asString().contains("ERROR");
        assertThat(output).doesNotContain(token, PHONE, "Zephira", "Quintelon", "zephira@example.test");
        verify(alerts).recordFailure(Channel.EMAIL, "UNSUBSCRIBE_NOT_RECORDED");
        verifyNoMoreInteractions(alerts);
    }

    private static void assertBusy(Answer answer) throws Exception {
        assertThat(answer.status()).isEqualTo(503);
        assertThat(answer.response().getHeaders("Retry-After")).containsExactly("2");
        assertThat(answer.response().getContentAsString(StandardCharsets.UTF_8)).isEqualTo("{\"code\":\"SERVICE_BUSY\","
                + "\"message\":\"Service momentanément occupé, réessayez dans quelques secondes.\"}");
    }

    private Answer stop() {
        return reply("STOP");
    }

    private Answer reply(String body) {
        return perform(() -> post(PATH).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("From", PHONE).param("Body", body).header("X-Twilio-Signature", TwilioSignatures.sign(
                        TOKEN, "http://localhost" + PATH, Map.of("From", PHONE, "Body", body))));
    }

    private Answer unsubscribe(String token) {
        return perform(() -> post("/api/public/unsubscribe/" + token));
    }

    private Answer perform(Callable<MockHttpServletRequestBuilder> request) {
        long start = System.nanoTime();
        try {
            MockHttpServletResponse response = mockMvc.perform(request.call()).andReturn().getResponse();
            return new Answer(response, Duration.ofNanos(System.nanoTime() - start));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Once what was recorded is applied. */
    private int optedOut() {
        job.applyDue();
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM waitlist_entries WHERE sms_opted_out_at IS NOT NULL", Integer.class);
    }

    private int unsubscribed() {
        job.applyDue();
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM waitlist_entries WHERE email_unsubscribed_at IS NOT NULL", Integer.class);
    }

    private String unsubscribeToken() {
        return jdbc.queryForObject("SELECT unsubscribe_token FROM waitlist_entries", String.class);
    }

    private HikariDataSource hikari() throws Exception {
        return dataSource.unwrap(HikariDataSource.class);
    }

    private Connection connection() {
        try {
            return dataSource.getConnection();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private void takeAllTheConnections() throws Exception {
        for (int i = 0; i < hikari().getMaximumPoolSize(); i++) {
            taken.add(dataSource.getConnection());
        }
    }

    private void releaseConnections() throws Exception {
        for (Connection connection : taken) {
            connection.close();
        }
        taken.clear();
    }
}
