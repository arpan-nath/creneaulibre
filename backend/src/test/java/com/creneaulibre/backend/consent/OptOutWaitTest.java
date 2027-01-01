package com.creneaulibre.backend.consent;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotStatus;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** What an opt-out holds while it waits, and for how long, with the real locks of the database. */
@IntegrationTest
@Timeout(90)
class OptOutWaitTest {

    private static final String PHONE = "+15145550101";

    @Autowired
    private ContactOptOuts optOuts;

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

    /** Many replies from one phone, during a slow call to the provider: the rest of the application keeps its pool. */
    @Test
    void theOptOutsThatWaitForAContactHoldNoConnection() throws Exception {
        int size = dataSource.unwrap(HikariDataSource.class).getMaximumPoolSize();
        List<Future<Integer>> stops = new ArrayList<>();
        try (Held contacts = hold("SELECT stripe FROM contact_send_locks FOR UPDATE")) {
            for (int i = 0; i < size + 5; i++) {
                stops.add(threads.submit(() -> optOuts.optOutSms(PHONE, OptOutSource.TWILIO_WEBHOOK)));
            }
            Thread.sleep(1_000);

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
            assertThat(stops).noneMatch(Future::isDone);
        }

        int changed = 0;
        for (Future<Integer> stop : stops) {
            changed += stop.get(20, TimeUnit.SECONDS);
        }
        assertThat(changed).isEqualTo(2);
    }

    /** Held by a claim, for example. MySQL would wait for 50 seconds (innodb_lock_wait_timeout). */
    @Test
    void theWaitForAnEntryEndsAtTheDeadline() throws Exception {
        try (Held entry = hold("SELECT id FROM waitlist_entries FOR UPDATE")) {
            long start = System.nanoTime();

            Throwable failure = catchThrowable(() -> threads.submit(this::stopWithAShortDeadline)
                    .get(30, TimeUnit.SECONDS));

            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .isBetween(Duration.ofMillis(1_900), Duration.ofMillis(3_500));
            assertThat(failure).hasRootCauseInstanceOf(OptOutTimeoutException.class);
        }
        assertThat(optedOut()).isZero();
        // Nothing is left behind.
        assertThat(optOuts.optOutSms(PHONE, OptOutSource.TWILIO_WEBHOOK)).isEqualTo(2);
    }

    /**
     * Locks that the opt-out does not take by itself: the foreign key of the audit log reads the clinic, for which MySQL
     * waits. H2 does not.
     */
    @Test
    void theOtherStatementsEndAtTheDeadlineAsWell() throws Exception {
        boolean recorded;
        try (Held clinic = hold("SELECT id FROM clinics FOR UPDATE")) {
            jdbc.update("INSERT INTO sms_dispatches (waitlist_entry_id, sent_at) "
                    + "SELECT MIN(id), '2027-01-01 00:00:00' FROM waitlist_entries");
            long start = System.nanoTime();

            Throwable failure = catchThrowable(() -> threads.submit(this::stopWithAShortDeadline)
                    .get(80, TimeUnit.SECONDS));

            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(4));
            recorded = failure == null;
            if (!recorded) {
                // Answered as 503, not as an unexpected error.
                assertThat(failure).hasRootCauseInstanceOf(OptOutTimeoutException.class);
            }
        }
        // All or nothing.
        assertThat(optedOut()).isEqualTo(recorded ? 2 : 0);
    }

    private int stopWithAShortDeadline() {
        return optOuts.optOutSms(PHONE, OptOutSource.TWILIO_WEBHOOK, null,
                new OptOutDeadline(Duration.ofSeconds(2), Duration.ofMillis(500)));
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
