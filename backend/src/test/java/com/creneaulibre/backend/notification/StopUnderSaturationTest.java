package com.creneaulibre.backend.notification;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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
import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * A STOP that arrives while all the connections of the real pool are taken, with the timeouts of application.yml. Twilio
 * does not repeat its request, and stops waiting after 15 seconds.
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

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    private final List<Connection> taken = new ArrayList<>();

    private record Answer(int status, Duration time) {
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

        assertThat(answer.status()).isEqualTo(500);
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

    private Answer stop() {
        long start = System.nanoTime();
        try {
            int status = mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .param("From", PHONE).param("Body", "STOP").header("X-Twilio-Signature", TwilioSignatures.sign(
                            TOKEN, "http://localhost" + PATH, Map.of("From", PHONE, "Body", "STOP"))))
                    .andReturn().getResponse().getStatus();
            return new Answer(status, Duration.ofNanos(System.nanoTime() - start));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private int optedOut() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM waitlist_entries WHERE sms_opted_out_at IS NOT NULL", Integer.class);
    }

    private HikariDataSource hikari() throws Exception {
        return dataSource.unwrap(HikariDataSource.class);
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
