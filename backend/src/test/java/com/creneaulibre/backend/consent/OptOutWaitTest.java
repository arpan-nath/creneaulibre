package com.creneaulibre.backend.consent;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.consent.InboundOptOut.Type;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.notification.OptOutInboxJob;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import org.springframework.jdbc.core.JdbcTemplate;

/** What applying an opt-out holds while it waits, and for how long, with the real locks of the database. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
@Timeout(90)
class OptOutWaitTest {

    private static final String PHONE = "+15145550101";

    @Autowired
    private InboundOptOuts inbox;

    @Autowired
    private OptOutInboxJob job;

    @Autowired
    private WaitlistEntryRepository entries;

    @Autowired
    private TestData data;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    private final ExecutorService threads = Executors.newCachedThreadPool();

    @BeforeEach
    void createEntries() {
        data.clear();
        Slot slot = data.slot(SlotStatus.OPEN);
        for (int i = 0; i < 2; i++) {
            entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), "Marie", "marie@example.com",
                    PHONE, NotifyChannel.BOTH, NOW));
        }
    }

    @AfterEach
    void stop() {
        threads.shutdownNow();
        data.clear();
    }

    /**
     * Many replies from one phone, during a slow call to the provider: all of them are answered, and the rest of the
     * application keeps its pool, even while several instances try to apply them.
     */
    @Test
    void theOptOutsThatWaitForAContactHoldNoConnection() throws Exception {
        int size = dataSource.unwrap(HikariDataSource.class).getMaximumPoolSize();
        try (Held contacts = hold("SELECT stripe FROM contact_send_locks FOR UPDATE")) {
            List<Future<?>> stops = new ArrayList<>();
            for (int i = 0; i < size + 5; i++) {
                stops.add(threads.submit(() -> inbox.recordSms(Type.STOP, PHONE, null)));
            }
            for (Future<?> stop : stops) {
                stop.get(2, TimeUnit.SECONDS);
            }
            List<Future<?>> runs = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                runs.add(threads.submit(() -> job.applyDue()));
            }
            for (Future<?> run : runs) {
                run.get(5, TimeUnit.SECONDS);
            }

            // As many as the pool has, all at once.
            List<Connection> requests = new ArrayList<>();
            long start = System.nanoTime();
            try {
                for (int i = 0; i < size; i++) {
                    requests.add(dataSource.getConnection());
                }
                assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
            } finally {
                for (Connection request : requests) {
                    request.close();
                }
            }
            assertThat(inboxSize()).isEqualTo(size + 5);
            assertThat(optedOut()).isZero();
        }

        job.applyDue();

        assertThat(optedOut()).isEqualTo(2);
        assertThat(inboxSize()).isZero();
    }

    /** Held by a claim, for example. MySQL would wait for 50 seconds (innodb_lock_wait_timeout), and the other tasks too. */
    @Test
    void theWaitForAnEntryIsShortAndLosesNothing(CapturedOutput output) throws Exception {
        inbox.recordSms(Type.STOP, PHONE, null);
        try (Held entry = hold("SELECT id FROM waitlist_entries FOR UPDATE")) {
            assertThat(timeOfARun()).isBetween(Duration.ofMillis(900), Duration.ofMillis(3_000));
            assertThat(inboxSize()).isEqualTo(1);
        }
        assertThat(optedOut()).isZero();
        assertThat(output).contains("OPT_OUT_DELAYED").doesNotContain("OPT_OUT_NOT_APPLIED", PHONE);

        // Free to be claimed again at once: the clock does not move.
        job.applyDue();

        assertThat(optedOut()).isEqualTo(2);
        assertThat(inboxSize()).isZero();
    }

    /**
     * Locks that the opt-out does not take by itself: the foreign key of the audit log reads the clinic, for which MySQL
     * waits. H2 does not.
     */
    @Test
    void theOtherStatementsEndAsWell() throws Exception {
        jdbc.update("INSERT INTO sms_dispatches (waitlist_entry_id, sent_at) "
                + "SELECT MIN(id), '2027-01-01 00:00:00' FROM waitlist_entries");
        inbox.recordSms(Type.STOP, PHONE, null);
        try (Held clinic = hold("SELECT id FROM clinics FOR UPDATE")) {
            assertThat(timeOfARun()).isLessThan(Duration.ofSeconds(6));
            // All or nothing.
            assertThat(optedOut()).isEqualTo(inboxSize() == 0 ? 2 : 0);
        }

        job.applyDue();

        assertThat(optedOut()).isEqualTo(2);
        assertThat(inboxSize()).isZero();
    }

    private Duration timeOfARun() throws Exception {
        long start = System.nanoTime();
        threads.submit(() -> job.applyDue()).get(30, TimeUnit.SECONDS);
        return Duration.ofNanos(System.nanoTime() - start);
    }

    private int inboxSize() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM inbound_opt_outs", Integer.class);
    }

    private int optedOut() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM waitlist_entries WHERE sms_opted_out_at IS NOT NULL", Integer.class);
    }

    /** Locks of a connection outside the pool, until it is closed. */
    private record Held(Connection connection) implements AutoCloseable {

        @Override
        public void close() throws Exception {
            connection.rollback();
            connection.close();
        }
    }

    private Held hold(String select) throws Exception {
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        Connection connection =
                DriverManager.getConnection(pool.getJdbcUrl(), pool.getUsername(), pool.getPassword());
        connection.setAutoCommit(false);
        connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        try (Statement statement = connection.createStatement()) {
            statement.executeQuery(select).close();
        }
        return new Held(connection);
    }
}
