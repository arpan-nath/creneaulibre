package com.creneaulibre.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.consent.ContactHasher;
import com.creneaulibre.backend.consent.ContactSuppressions;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@IntegrationTest
class ClinicDeletionSuppressionsTest {

    private static final String PHONE = "+15145550177";
    private static final String EMAIL = "same@example.com";

    @Autowired
    private DemoClinicCleanupService cleanup;
    @Autowired
    private DemoClinicSeeder seeder;
    @Autowired
    private ContactSuppressions suppressions;
    @Autowired
    private ContactHasher hasher;
    @Autowired
    private ClinicRepository clinics;
    @Autowired
    private SlotRepository slots;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private Clock clock;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private TestData data;

    private long deleted;
    private long other;

    @BeforeEach
    void setUp() {
        data.clear();
        deleted = demo("deleted", "2027-01-14 11:00:00");
        other = demo("other", "2027-01-15 11:00:00");
        suppressions.record(ContactChannel.EMAIL, deleted, EMAIL, "PUBLIC_UNSUBSCRIBE", clock.instant());
        suppressions.record(ContactChannel.EMAIL, deleted, "second@example.com", "PUBLIC_UNSUBSCRIBE", clock.instant());
        suppressions.record(ContactChannel.EMAIL, other, EMAIL, "PUBLIC_UNSUBSCRIBE", clock.instant());
        suppressions.record(ContactChannel.SMS, null, PHONE, "TWILIO_WEBHOOK", clock.instant());
    }

    @AfterEach
    void clear() {
        data.clear();
    }

    @Test
    void deletingAClinicDeletesOnlyItsEmailSuppressionsAndKeepsTheGlobalSmsSuppression() {
        assertThat(cleanup.purgeExpired()).isEqualTo(1);

        assertThat(clinics.existsById(deleted)).isFalse();
        assertThat(emailCount(deleted)).as("email suppressions of the deleted clinic").isZero();
        assertThat(suppressions.isSuppressed(ContactChannel.SMS, null, PHONE))
                .as("global SMS suppression").isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM contact_suppressions WHERE channel = 'SMS' AND scope_clinic_id = 0 "
                        + "AND contact_hash = ?", Integer.class, hasher.hash(ContactChannel.SMS, PHONE))).isEqualTo(1);
        assertThat(clinics.existsById(other)).isTrue();
        assertThat(emailCount(other)).as("email suppressions of another clinic").isEqualTo(1);
        assertThat(suppressions.isSuppressed(ContactChannel.EMAIL, other, EMAIL)).isTrue();
    }

    @Test
    void aFailedClinicDeletionRollsBackTheDeletionOfItsSuppressions() {
        List<Map<String, Object>> before = jdbc.queryForList("SELECT * FROM contact_suppressions ORDER BY id");
        List<Integer> emailRowsBeforeFailure = new ArrayList<>();
        JdbcTemplate failing = new JdbcTemplate(jdbc.getDataSource()) {
            @Override
            public int update(String sql, Object... args) {
                if (sql.startsWith("DELETE FROM clinics")) {
                    emailRowsBeforeFailure.add(emailCount(deleted));
                    throw new QueryTimeoutException("Simulated failure deleting the clinic");
                }
                return super.update(sql, args);
            }
        };
        DemoClinicCleanupService service =
                new DemoClinicCleanupService(clinics, slots, failing, clock, transactionManager);

        assertThat(service.purgeExpired()).isZero();

        // The email suppressions were deleted in the same transaction, right before the failure.
        assertThat(emailRowsBeforeFailure).containsExactly(0);
        assertThat(clinics.existsById(deleted)).isTrue();
        assertThat(clinics.existsById(other)).isTrue();
        assertThat(jdbc.queryForList("SELECT * FROM contact_suppressions ORDER BY id"))
                .containsExactlyElementsOf(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE clinic_id = ?",
                Integer.class, deleted)).isPositive();

        assertThat(cleanup.purgeExpired()).isEqualTo(1);
        assertThat(emailCount(deleted)).isZero();
    }

    private long demo(String name, String createdAt) {
        long id = seeder.create(name).getClinic().getId();
        jdbc.update("UPDATE clinics SET created_at = ?, is_demo = TRUE WHERE id = ?", createdAt, id);
        return id;
    }

    private int emailCount(long clinicId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM contact_suppressions WHERE channel = 'EMAIL' AND clinic_id = ?",
                Integer.class, clinicId);
    }
}
