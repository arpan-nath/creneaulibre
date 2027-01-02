package com.creneaulibre.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.dto.AdminStatsResponse.DailySessions;
import com.creneaulibre.backend.dto.AdminStatsResponse.DemoSessions;
import com.creneaulibre.backend.repository.AdminStatsRepository;
import com.creneaulibre.backend.repository.FillByCancellationRepository;
import com.creneaulibre.backend.repository.SmsLatencyRepository;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.security.AdminProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** Daily count of the demo sessions. The clock is fixed at 2027-01-15T12:00:00Z unless a test uses its own. */
@IntegrationTest
class DemoSessionDailyTest {

    private static final int THREADS = 12;
    private static final LocalDate TODAY = LocalDate.parse("2027-01-15");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DemoSessionCounter counter;

    @Autowired
    private DemoClinicSeeder seeder;

    @Autowired
    private DemoClinicCleanupService cleanup;

    @Autowired
    private AdminStatsRepository statsRepository;

    @Autowired
    private AdminProperties admin;

    @Autowired
    private ClinicRepository clinics;

    @Autowired
    private TestData data;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void clear() {
        data.clear();
    }

    @Test
    void eachDemoIsCountedToday() throws Exception {
        for (int i = 1; i <= 3; i++) {
            mockMvc.perform(post("/api/auth/demo")).andExpect(status().isCreated());

            assertThat(counts()).isEqualTo(Map.of(TODAY, i));
        }
    }

    @Test
    void aFailedAttemptIsNotCounted() {
        seeder.create("0123abcd");

        assertThatThrownBy(() -> seeder.create("0123abcd")).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(counts()).isEqualTo(Map.of(TODAY, 1));
    }

    /** The row does not exist yet: the threads also compete to create it. */
    @RepeatedTest(10)
    void parallelIncrementsAreAllCounted() throws Exception {
        inParallel(() -> {
            counter.increment();
            return null;
        });

        assertThat(counts()).isEqualTo(Map.of(TODAY, THREADS));
    }

    /** Here each increment is part of the longer transaction that creates the clinic. */
    @RepeatedTest(3)
    void parallelDemosAreAllCounted() throws Exception {
        inParallel(() -> mockMvc.perform(post("/api/auth/demo")).andExpect(status().isCreated()));

        assertThat(counts()).isEqualTo(Map.of(TODAY, THREADS));
        assertThat(clinics.count()).isEqualTo(THREADS);
    }

    @Test
    void thePurgeKeepsTheCounts() {
        seeder.create("00000001");
        seeder.create("00000002");
        jdbc.update("UPDATE clinics SET created_at = '2027-01-10 00:00:00'");
        insert(TODAY.minusDays(5), 4);

        assertThat(cleanup.purgeExpired()).isEqualTo(2);

        assertThat(clinics.count()).isZero();
        assertThat(counts()).isEqualTo(Map.of(TODAY, 2, TODAY.minusDays(5), 4));
    }

    /** Toronto is at UTC-5 in winter and UTC-4 in summer. */
    @ParameterizedTest
    @CsvSource({
            "2026-12-31T03:30:00Z, 2026-12-30",
            "2026-12-31T04:59:59Z, 2026-12-30",
            "2026-12-31T05:00:00Z, 2026-12-31",
            "2026-12-31T05:30:00Z, 2026-12-31",
            "2026-07-01T03:59:59Z, 2026-06-30",
            "2026-07-01T04:00:00Z, 2026-07-01"})
    void theDayIsTheOneInToronto(Instant now, LocalDate expected) {
        counterAt(now).increment();

        assertThat(counts()).isEqualTo(Map.of(expected, 1));
    }

    @Test
    void theStatisticsFollowTheTorontoCalendar() {
        Instant evening = Instant.parse("2026-12-31T03:30:00Z");
        Instant afterMidnight = Instant.parse("2026-12-31T05:30:00Z");
        counterAt(evening).increment();
        counterAt(evening).increment();
        counterAt(afterMidnight).increment();

        DemoSessions before = statsAt(evening);
        DemoSessions after = statsAt(afterMidnight);

        assertThat(before.daily()).last().isEqualTo(new DailySessions(LocalDate.parse("2026-12-30"), 2));
        assertThat(before.last7Days()).isEqualTo(2);
        assertThat(after.daily()).endsWith(new DailySessions(LocalDate.parse("2026-12-30"), 2),
                new DailySessions(LocalDate.parse("2026-12-31"), 1));
        assertThat(after.last7Days()).isEqualTo(3);
    }

    @Test
    void theWindowsAre7And30DaysWithZerosForTheMissingOnes() {
        Instant now = Instant.parse("2026-12-31T03:30:00Z");
        LocalDate today = LocalDate.parse("2026-12-30");
        insert(today, 1);
        insert(today.minusDays(6), 10);
        insert(today.minusDays(7), 100);
        insert(today.minusDays(29), 1_000);
        insert(today.minusDays(30), 10_000);
        // Already the next day in UTC, but not in Toronto.
        insert(today.plusDays(1), 100_000);

        DemoSessions sessions = statsAt(now);

        assertThat(sessions.last7Days()).isEqualTo(11);
        assertThat(sessions.last30Days()).isEqualTo(1_111);
        assertThat(sessions.daily()).extracting(DailySessions::date)
                .containsExactlyElementsOf(today.minusDays(29).datesUntil(today.plusDays(1)).toList())
                .hasSize(30);
        assertThat(sessions.daily()).filteredOn(day -> day.sessions() != 0).containsExactly(
                new DailySessions(today.minusDays(29), 1_000),
                new DailySessions(today.minusDays(7), 100),
                new DailySessions(today.minusDays(6), 10),
                new DailySessions(today, 1));
    }

    private DemoSessionCounter counterAt(Instant now) {
        return new DemoSessionCounter(jdbc, Clock.fixed(now, ZoneOffset.UTC));
    }

    private DemoSessions statsAt(Instant now) {
        return new AdminStatsService(statsRepository, new SmsLatencyRepository(jdbc), new FillByCancellationRepository(jdbc), counterAt(now), admin, Clock.fixed(now, ZoneOffset.UTC))
                .stats().demoSessions();
    }

    private void insert(LocalDate day, int sessions) {
        jdbc.update("INSERT INTO demo_session_daily (`day`, sessions) VALUES (?, ?)", day, sessions);
    }

    private Map<LocalDate, Integer> counts() {
        Map<LocalDate, Integer> counts = new HashMap<>();
        jdbc.query("SELECT `day`, sessions FROM demo_session_daily",
                rs -> {
                    counts.put(rs.getObject(1, LocalDate.class), rs.getInt(2));
                });
        return counts;
    }

    private static void inParallel(Callable<?> action) throws Exception {
        CyclicBarrier start = new CyclicBarrier(THREADS);
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return action.call();
                }));
            }
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
