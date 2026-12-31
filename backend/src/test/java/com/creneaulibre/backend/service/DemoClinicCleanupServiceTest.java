package com.creneaulibre.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** The clock is fixed at 2027-01-15T12:00:00Z. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class DemoClinicCleanupServiceTest {

    private static final String OLD = "2027-01-14 11:59:59";
    private static final String EXACTLY_24_HOURS = "2027-01-14 12:00:00";
    private static final String RECENT = "2027-01-15 11:00:00";

    @Autowired
    private DemoClinicCleanupService cleanup;

    @Autowired
    private DemoClinicSeeder seeder;

    @Autowired
    private ClinicRepository clinics;

    @Autowired
    private TestData data;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SlotRepository slots;

    @Autowired
    private Clock clock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    @AfterEach
    void clear() {
        data.clear();
    }

    @Test
    void deletesAnOldDemoClinicWithAllItsData(CapturedOutput output) {
        long old = clinic("old", OLD, true);
        assertThat(rowsOf(old)).allSatisfy((table, rows) -> assertThat(rows).as(table).isPositive());

        assertThat(cleanup.purgeExpired()).isEqualTo(1);

        // Counted without any filter: nothing may be left behind, even detached from its clinic.
        for (String table : List.of("clinics", "users", "staff_invitations", "services", "waitlist_entries", "slots",
                "slot_offers", "audit_logs")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class)).as(table).isZero();
        }
        assertThat(clinics.findById(old)).isEmpty();
        assertThat(output).contains("1 demo clinic(s) purged");
    }

    @Test
    void keepsEveryOtherClinicUntouched() {
        long old = clinic("old", OLD, true);
        long older = clinic("older", "2026-01-01 00:00:00", true);
        List<Long> kept = List.of(
                clinic("exact", EXACTLY_24_HOURS, true),
                clinic("recent", RECENT, true),
                clinic("real", "2026-01-01 00:00:00", false));
        List<Map<String, Integer>> before = kept.stream().map(this::rowsOf).toList();

        assertThat(cleanup.purgeExpired()).isEqualTo(2);

        assertThat(clinics.existsById(old)).isFalse();
        assertThat(clinics.existsById(older)).isFalse();
        assertThat(kept.stream().map(this::rowsOf).toList()).isEqualTo(before);
    }

    @Test
    void hasNothingToDoWithoutOldDemos() {
        assertThat(cleanup.purgeExpired()).isZero();
        clinic("recent", RECENT, true);

        assertThat(cleanup.purgeExpired()).isZero();
        assertThat(clinics.count()).isEqualTo(1);
    }

    @Test
    void deletesNothingWhenTheDemosCannotBeListedAndRetriesAtTheNextRun(CapturedOutput output) {
        long old = clinic("old", OLD, true);
        List<Long> kept = List.of(clinic("recent", RECENT, true), clinic("real", "2026-01-01 00:00:00", false));
        List<Map<String, Integer>> keptBefore = kept.stream().map(this::rowsOf).toList();
        Map<String, Integer> oldBefore = rowsOf(old);
        // The real repository, except that the first search fails.
        ClinicRepository flaky = mock(ClinicRepository.class, delegatesTo(clinics));
        doThrow(new QueryTimeoutException("Search failed")).doAnswer(delegatesTo(clinics))
                .when(flaky).findDemoIdsCreatedBefore(any());
        DemoClinicCleanupService service =
                new DemoClinicCleanupService(flaky, slots, jdbc, clock, transactionManager);

        assertThat(service.purgeExpired()).isZero();

        assertThat(rowsOf(old)).isEqualTo(oldBefore);
        assertThat(kept.stream().map(this::rowsOf).toList()).isEqualTo(keptBefore);
        assertThat(clinics.count()).isEqualTo(3);
        assertThat(output).contains("Expired demo clinics could not be listed").doesNotContain("Search failed");

        assertThat(service.purgeExpired()).isEqualTo(1);

        assertThat(clinics.existsById(old)).isFalse();
        assertThat(rowsOf(old).values()).containsOnly(0);
        assertThat(kept.stream().map(this::rowsOf).toList()).isEqualTo(keptBefore);
        assertThat(clinics.count()).isEqualTo(2);
    }

    /** The demo data (including claimed slots, which refer to their patient), an invitation, and a log of its owner. */
    private long clinic(String id, String createdAt, boolean demo) {
        long clinicId = seeder.create(id).getClinic().getId();
        jdbc.update("UPDATE clinics SET created_at = ?, is_demo = ? WHERE id = ?", createdAt, demo, clinicId);
        jdbc.update("INSERT INTO staff_invitations (clinic_id, email, token, expires_at) VALUES (?, ?, ?, ?)",
                clinicId, "staff@example.com", TestData.newToken(), "2027-01-20 12:00:00");
        jdbc.update("""
                INSERT INTO audit_logs (clinic_id, actor_user_id, actor_email, actor_role, action, entity_type)
                SELECT clinic_id, id, email, 'OWNER', 'SLOT_CREATED', 'SLOT' FROM users WHERE clinic_id = ?
                """, clinicId);
        return clinicId;
    }

    private Map<String, Integer> rowsOf(long clinicId) {
        Map<String, Integer> rows = new LinkedHashMap<>();
        for (String table : List.of("users", "staff_invitations", "services", "waitlist_entries", "slots",
                "audit_logs")) {
            rows.put(table, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM " + table + " WHERE clinic_id = ?", Integer.class, clinicId));
        }
        rows.put("claimed slots", jdbc.queryForObject(
                "SELECT COUNT(*) FROM slots WHERE clinic_id = ? AND claimed_by_entry_id IS NOT NULL",
                Integer.class, clinicId));
        rows.put("slot_offers", jdbc.queryForObject("""
                SELECT COUNT(*) FROM slot_offers o JOIN slots s ON s.id = o.slot_id WHERE s.clinic_id = ?
                """, Integer.class, clinicId));
        return rows;
    }
}
