package com.creneaulibre.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Le démarrage du contexte valide aussi les entités contre le schéma (ddl-auto=validate). */
@IntegrationTest
class SchemaMigrationTest {

    @Autowired
    private Flyway flyway;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void appliesTheMigrationsInOrder() {
        assertThat(flyway.info().applied())
                .allSatisfy(migration -> assertThat(migration.getState()).isEqualTo(MigrationState.SUCCESS))
                .extracting(migration -> migration.getVersion().getVersion()).containsExactly(
                        "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11");
    }

    @Test
    void v2AddsTheBillingAndConsentColumns() {
        assertThat(columnsOf("clinics")).containsAllEntriesOf(Map.of(
                "stripe_customer_id", "YES",
                "stripe_subscription_id", "YES",
                "subscription_plan", "NO",
                "subscription_status", "NO",
                "trial_ends_at", "YES",
                "current_period_end", "YES",
                "last_stripe_event_created_at", "YES"));
        assertThat(columnsOf("waitlist_entries")).containsEntry("consent_given_at", "YES");
    }

    @Test
    void v3AddsTheCalendarTokenAndTheInvitations() {
        assertThat(columnsOf("clinics")).containsEntry("calendar_feed_token", "YES");
        assertThat(columnsOf("staff_invitations")).containsExactlyInAnyOrderEntriesOf(Map.of(
                "id", "NO",
                "clinic_id", "NO",
                "email", "NO",
                "role", "NO",
                "token", "NO",
                "status", "NO",
                "expires_at", "NO",
                "accepted_at", "YES",
                "created_at", "NO"));
    }

    @Test
    void v4AddsTheOptionalServicePrice() {
        assertThat(columnsOf("services")).containsEntry("price_cents", "YES");
    }

    @Test
    void v4AddsTheMandatoryDemoFlag() {
        assertThat(columnsOf("clinics")).containsEntry("is_demo", "NO");
    }

    @Test
    void v4DoesNotTurnExistingClinicsIntoDemos() {
        String url = "jdbc:h2:mem:migration-demo;MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;"
                + "DB_CLOSE_DELAY=-1;TIME ZONE=UTC";
        JdbcTemplate old = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        Flyway.configure().dataSource(url, "sa", "").target("3").load().migrate();
        old.update("INSERT INTO clinics (name, slug, contact_email) VALUES ('A', 'a', 'a@b.ca')");

        Flyway.configure().dataSource(url, "sa", "").load().migrate();

        assertThat(old.queryForList("SELECT is_demo FROM clinics", Boolean.class)).containsExactly(false);
    }

    @Test
    void v5AddsTheAuditLogs() {
        assertThat(columnsOf("audit_logs")).containsExactlyInAnyOrderEntriesOf(Map.of(
                "id", "NO",
                "clinic_id", "NO",
                "actor_user_id", "YES",
                "actor_email", "YES",
                "actor_role", "YES",
                "action", "NO",
                "entity_type", "NO",
                "entity_id", "YES",
                "metadata_json", "YES",
                "created_at", "NO"));
    }

    /** The id is last, as in the sort of the API, so that a page can be read in the order of the index. */
    @Test
    void v5IndexesTheAuditLogsInTheOrderOfTheirPages() {
        assertThat(indexColumnsOf("audit_logs"))
                .containsEntry("idx_audit_logs_clinic_created", List.of("clinic_id", "created_at", "id"))
                .containsEntry("idx_audit_logs_clinic_action", List.of("clinic_id", "action", "created_at", "id"))
                .containsEntry("idx_audit_logs_clinic_entity", List.of("clinic_id", "entity_type", "entity_id"));
    }

    @Test
    void v5KeepsTheLogsOfADeletedUserButNotOfADeletedClinic() {
        jdbc.update("DELETE FROM clinics");
        try {
            jdbc.update("INSERT INTO clinics (name, slug, contact_email) VALUES ('A', 'a', 'a@b.ca')");
            jdbc.update("""
                    INSERT INTO users (clinic_id, email, password_hash) SELECT id, 'a@b.ca', 'x' FROM clinics
                    """);
            jdbc.update("""
                    INSERT INTO audit_logs (clinic_id, actor_user_id, actor_email, actor_role, action, entity_type)
                    SELECT clinic_id, id, email, 'OWNER', 'SLOT_CREATED', 'SLOT' FROM users
                    """);

            jdbc.update("DELETE FROM users");

            assertThat(jdbc.queryForMap("SELECT actor_user_id, actor_email, actor_role FROM audit_logs"))
                    .containsEntry("actor_user_id", null)
                    .containsEntry("actor_email", "a@b.ca")
                    .containsEntry("actor_role", "OWNER");

            jdbc.update("DELETE FROM clinics");

            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs", Integer.class)).isZero();
        } finally {
            jdbc.update("DELETE FROM clinics");
        }
    }

    @Test
    void v6AddsTheOptionalContactInfoOfTheClinic() {
        assertThat(columnsOf("clinics")).containsEntry("address", "YES").containsEntry("phone", "YES");
    }

    @Test
    void v6LeavesTheContactInfoOfExistingClinicsEmpty() {
        String url = "jdbc:h2:mem:migration-contact;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1;TIME ZONE=UTC";
        JdbcTemplate old = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        Flyway.configure().dataSource(url, "sa", "").target("5").load().migrate();
        old.update("INSERT INTO clinics (name, slug, contact_email) VALUES ('A', 'a', 'a@b.ca')");

        Flyway.configure().dataSource(url, "sa", "").load().migrate();

        assertThat(old.queryForMap("SELECT address, phone FROM clinics"))
                .containsEntry("address", null).containsEntry("phone", null);
    }

    @Test
    void v7AddsTheDailyCountOfDemoSessions() {
        assertThat(columnsOf("demo_session_daily")).containsExactlyInAnyOrderEntriesOf(Map.of(
                "day", "NO",
                "sessions", "NO"));
    }

    @Test
    void v7KeepsOneRowPerDayStartingAtZero() {
        String url = "jdbc:h2:mem:migration-demo-sessions;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1;TIME ZONE=UTC";
        JdbcTemplate fresh = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        assertThat(Flyway.configure().dataSource(url, "sa", "").load().migrate().migrationsExecuted).isEqualTo(11);
        String insert = "INSERT INTO demo_session_daily (`day`) VALUES ('2026-12-30')";

        fresh.update(insert);

        assertThat(fresh.queryForObject("SELECT sessions FROM demo_session_daily", Integer.class)).isZero();
        assertThatThrownBy(() -> fresh.update(insert)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void v8AddsTheConsentOfEachChannel() {
        assertThat(columnsOf("waitlist_entries")).containsAllEntriesOf(Map.of(
                "consent_given_at", "YES",
                "sms_consent_at", "YES",
                "email_consent_at", "YES",
                "consent_source", "YES",
                "consent_text_version", "YES",
                "consent_recorded_by_user_id", "YES",
                "sms_opted_out_at", "YES",
                "email_unsubscribed_at", "YES",
                "unsubscribe_token", "NO"));
        assertThat(indexColumnsOf("waitlist_entries"))
                .containsEntry("idx_waitlist_sms_opt_out", List.of("sms_opted_out_at", "patient_phone"))
                .containsEntry("idx_waitlist_email_opt_out", List.of("email_unsubscribed_at", "patient_email"));
    }

    /** Only the patients of the public form consented, and only for the channels that they chose. */
    @Test
    void v8KeepsTheConsentOfThePublicFormOnly() {
        String url = "jdbc:h2:mem:migration-consent;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1;TIME ZONE=UTC";
        JdbcTemplate old = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        Flyway.configure().dataSource(url, "sa", "").target("7").load().migrate();
        old.update("INSERT INTO clinics (name, slug, contact_email) VALUES ('A', 'a', 'a@b.ca')");
        old.update("INSERT INTO services (clinic_id, name) SELECT id, 'S' FROM clinics");
        String insert = """
                INSERT INTO waitlist_entries (clinic_id, service_id, patient_name, patient_email, patient_phone,
                    notify_channel, consent_given_at) SELECT clinic_id, id, ?, ?, ?, ?, ? FROM services""";
        String given = "2026-06-01 10:00:00";
        old.update(insert, "form both", "p@example.com", "+15145550199", "BOTH", given);
        old.update(insert, "form sms", "p@example.com", "+15145550199", "SMS", given);
        old.update(insert, "form email", "p@example.com", "+15145550199", "EMAIL", given);
        old.update(insert, "form blank phone", "p@example.com", " ", "BOTH", given);
        old.update(insert, "form no email", null, "+15145550199", "BOTH", given);
        old.update(insert, "clinic", "p@example.com", "+15145550199", "BOTH", null);

        Flyway.configure().dataSource(url, "sa", "").load().migrate();

        assertThat(old.query("SELECT * FROM waitlist_entries ORDER BY id", (rs, row) -> String.join("|",
                rs.getString("patient_name"), date(rs, "sms_consent_at"), date(rs, "email_consent_at"),
                date(rs, "consent_given_at"), rs.getString("consent_source"), rs.getString("consent_text_version"))))
                .containsExactly(
                        "form both|2026-06-01|2026-06-01|2026-06-01|PATIENT_FORM|v1-legacy",
                        "form sms|2026-06-01|-|2026-06-01|PATIENT_FORM|v1-legacy",
                        "form email|-|2026-06-01|2026-06-01|PATIENT_FORM|v1-legacy",
                        "form blank phone|-|2026-06-01|2026-06-01|PATIENT_FORM|v1-legacy",
                        "form no email|2026-06-01|-|2026-06-01|PATIENT_FORM|v1-legacy",
                        "clinic|-|-|-|null|null");
        assertThat(old.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE sms_opted_out_at IS NOT NULL "
                + "OR email_unsubscribed_at IS NOT NULL", Integer.class)).isZero();
        assertThat(old.queryForList("SELECT unsubscribe_token FROM waitlist_entries", String.class))
                .hasSize(6).doesNotHaveDuplicates().allSatisfy(token -> assertThat(token).hasSizeGreaterThan(31));
    }

    /** The list of the columns is exact: no contact, name, link or token of a patient may be copied there. */
    @Test
    void v9AddsTheOutboxWithoutAnyPatientData() {
        assertThat(columnsOf("notification_outbox")).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(
                Map.entry("id", "NO"),
                Map.entry("offer_id", "NO"),
                Map.entry("clinic_id", "NO"),
                Map.entry("channel", "NO"),
                Map.entry("status", "NO"),
                Map.entry("attempt_count", "NO"),
                Map.entry("next_attempt_at", "NO"),
                Map.entry("claimed_until", "YES"),
                Map.entry("last_error_code", "YES"),
                Map.entry("provider_message_id", "YES"),
                Map.entry("delivery_status", "YES"),
                Map.entry("provider_accepted_at", "YES"),
                Map.entry("delivered_at", "YES"),
                Map.entry("delivery_error_code", "YES"),
                Map.entry("delivery_checked_at", "YES"),
                Map.entry("delivery_unresolved_at", "YES"),
                Map.entry("delivery_claimed_until", "YES"),
                Map.entry("created_at", "NO"),
                Map.entry("updated_at", "NO")));
        assertThat(indexColumnsOf("notification_outbox"))
                .containsEntry("idx_outbox_due", List.of("status", "next_attempt_at", "claimed_until"))
                .containsEntry("idx_outbox_sms_latency", List.of("channel", "delivery_status", "delivered_at"))
                .containsEntry("idx_outbox_sms_created", List.of("channel", "created_at"))
                .containsValue(List.of("offer_id", "channel"))
                .containsValue(List.of("provider_message_id"));
    }

    /** m7: the creation of an outbox row is stored to the microsecond, so that the latency is measured to the millisecond. */
    @Test
    void v10StoresTheCreationOfTheOutboxToTheMicrosecond() {
        assertThat(jdbc.queryForObject("""
                SELECT datetime_precision FROM information_schema.columns WHERE table_schema = SCHEMA()
                    AND table_name = 'notification_outbox' AND column_name = 'created_at'
                """, Integer.class)).isEqualTo(6);
    }

    /**
     * V10 is a Java migration whose steps skip what is already done: running it again on a schema that already has it
     * changes nothing and fails nowhere, as after a failure in the middle followed by flyway repair.
     */
    @Test
    void v10CanBeRunAgainWithoutError() {
        String url = "jdbc:h2:mem:migration-v10-again;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1;TIME ZONE=UTC";
        JdbcTemplate fresh = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        Flyway.configure().dataSource(url, "sa", "").load().migrate();
        fresh.execute((ConnectionCallback<Void>) connection -> {
            new db.migration.V10__delivery_status().migrate(new org.flywaydb.core.api.migration.Context() {
                @Override
                public org.flywaydb.core.api.configuration.Configuration getConfiguration() {
                    return null;
                }

                @Override
                public java.sql.Connection getConnection() {
                    return connection;
                }
            });
            return null;
        });
        assertThat(fresh.queryForObject("""
                SELECT datetime_precision FROM information_schema.columns WHERE table_schema = SCHEMA()
                    AND table_name = 'notification_outbox' AND column_name = 'created_at'
                """, Integer.class)).isEqualTo(6);
        assertThat(fresh.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = SCHEMA()
                    AND table_name = 'notification_outbox' AND column_name LIKE 'delivery_%'
                """, Integer.class)).isEqualTo(5);
    }

    /**
     * The only column is a number that the migration wrote: there is nowhere to store a contact, nor anything computed from
     * it, such as a hash, which is personal data too. No foreign key: see V9.
     */
    @Test
    void v9AddsTheContactLocksWithNoOtherColumnThanTheStripe() {
        assertThat(columnsOf("contact_send_locks")).containsExactlyInAnyOrderEntriesOf(Map.of("stripe", "NO"));
        assertThat(indexColumnsOf("contact_send_locks")).hasSize(1).containsValue(List.of("stripe"));
        assertThat(jdbc.queryForObject("""
                SELECT LOWER(data_type) FROM information_schema.columns
                WHERE table_schema = SCHEMA() AND table_name = 'contact_send_locks'""", String.class))
                .isIn("int", "integer");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.table_constraints
                WHERE table_schema = SCHEMA() AND table_name = 'contact_send_locks'
                    AND constraint_type = 'FOREIGN KEY'""", Integer.class)).isZero();
    }

    /**
     * The only table of V9 with a contact, kept until the opt-out is applied. No foreign key: the cascades of MySQL 9.7.4
     * (see V9) and the deletion of a clinic must not make an opt-out disappear or fail.
     */
    @Test
    void v9AddsTheInboxOfTheOptOuts() {
        assertThat(columnsOf("inbound_opt_outs")).containsExactlyInAnyOrderEntriesOf(Map.of(
                "id", "NO", "type", "NO", "contact_key", "YES", "clinic_id", "YES", "entry_id", "YES",
                "received_at", "NO", "processed_at", "YES", "claimed_until", "YES"));
        assertThat(indexColumnsOf("inbound_opt_outs"))
                .containsEntry("idx_inbound_contact", List.of("contact_key", "received_at", "id"))
                .containsEntry("idx_inbound_due", List.of("processed_at", "received_at", "id"));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.table_constraints
                WHERE table_schema = SCHEMA() AND table_name = 'inbound_opt_outs'
                    AND constraint_type = 'FOREIGN KEY'""", Integer.class)).isZero();
        // Two requests within the same second keep their order.
        assertThat(jdbc.queryForObject("""
                SELECT MIN(datetime_precision) FROM information_schema.columns WHERE table_schema = SCHEMA()
                    AND table_name = 'inbound_opt_outs' AND column_name IN ('received_at', 'processed_at', 'claimed_until')
                """, Integer.class)).isEqualTo(6);
    }

    /** The order of the last opt-out, as in the inbox. Optional: the previous version of the application ignores them. */
    @Test
    void v9AddsTheOrderOfTheLastSmsOptOut() {
        assertThat(columnsOf("waitlist_entries")).containsAllEntriesOf(Map.of(
                "sms_last_opt_out_at", "YES", "sms_last_opt_out_id", "YES"));
        assertThat(jdbc.queryForObject("""
                SELECT datetime_precision FROM information_schema.columns WHERE table_schema = SCHEMA()
                    AND table_name = 'waitlist_entries' AND column_name = 'sms_last_opt_out_at'
                """, Integer.class)).isEqualTo(6);
    }

    /** In the shared database, so after whatever the other tests did: nothing adds nor deletes a row. */
    @Test
    void v9CreatesAllTheStripes() {
        assertThat(jdbc.queryForList("SELECT stripe FROM contact_send_locks ORDER BY stripe", Integer.class))
                .isEqualTo(IntStream.range(0, 4096).boxed().toList());
    }

    /**
     * MySQL 9.7.4 handles foreign keys in the SQL layer by default. A cascading foreign key from
     * notification_outbox to slot_offers made DELETE FROM clinics leave offers behind. V8 alone does not.
     */
    @Test
    void deletingAClinicLeavesNoOfferBehind() {
        jdbc.update("DELETE FROM notification_outbox");
        jdbc.update("DELETE FROM slot_offers");
        jdbc.update("DELETE FROM slots");
        jdbc.update("DELETE FROM waitlist_entries");
        jdbc.update("DELETE FROM services");
        jdbc.update("DELETE FROM clinics");
        jdbc.update("INSERT INTO clinics (id, name, slug, contact_email) VALUES (9001, 'Fake', 'fake-cascade', 'fake@example.test')");
        jdbc.update("INSERT INTO services (id, clinic_id, name) VALUES (9001, 9001, 'Fake service')");
        jdbc.update("""
                INSERT INTO waitlist_entries (id, clinic_id, service_id, patient_name, unsubscribe_token)
                VALUES (9001, 9001, 9001, 'Fake A', 'cascade-token-1'), (9002, 9001, 9001, 'Fake B', 'cascade-token-2')""");
        jdbc.update("""
                INSERT INTO slots (id, clinic_id, service_id, practitioner_name, starts_at, ends_at, status)
                VALUES (9001, 9001, 9001, 'Dr Fake', '2027-01-15 14:00:00', '2027-01-15 15:00:00', 'OPEN'),
                       (9002, 9001, 9001, 'Dr Fake', '2027-01-16 14:00:00', '2027-01-16 15:00:00', 'OPEN')""");
        jdbc.update("""
                INSERT INTO slot_offers (id, slot_id, waitlist_entry_id, token, expires_at)
                VALUES (9001, 9001, 9001, 'cascade-offer-1', '2027-01-15 12:30:00'),
                       (9002, 9002, 9002, 'cascade-offer-2', '2027-01-16 12:30:00')""");
        jdbc.update("""
                INSERT INTO notification_outbox (offer_id, clinic_id, channel, status, next_attempt_at)
                VALUES (9001, 9001, 'EMAIL', 'SENT', '2027-01-15 12:00:00'),
                       (9002, 9001, 'SMS', 'SENT', '2027-01-16 12:00:00')""");
        try {
            jdbc.update("DELETE FROM clinics WHERE id = 9001");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM slot_offers WHERE id IN (9001, 9002)", Integer.class))
                    .as("offers left after DELETE FROM clinics")
                    .isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE clinic_id = 9001", Integer.class))
                    .isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE clinic_id = 9001", Integer.class))
                    .isZero();
        } finally {
            jdbc.update("DELETE FROM notification_outbox WHERE clinic_id = 9001 OR offer_id IN (9001, 9002)");
            jdbc.update("DELETE FROM slot_offers WHERE id IN (9001, 9002)");
            jdbc.update("DELETE FROM slots WHERE id IN (9001, 9002)");
            jdbc.update("DELETE FROM waitlist_entries WHERE id IN (9001, 9002)");
            jdbc.update("DELETE FROM services WHERE id = 9001");
            jdbc.update("DELETE FROM clinics WHERE id = 9001");
        }
    }

    /** A message about an earlier offer already left, or is too late. */
    @Test
    void v9DoesNotSendTheEarlierOffersAgain() {
        String url = "jdbc:h2:mem:migration-outbox;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1;TIME ZONE=UTC";
        JdbcTemplate old = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        Flyway.configure().dataSource(url, "sa", "").target("8").load().migrate();
        old.update("INSERT INTO clinics (name, slug, contact_email) VALUES ('A', 'a', 'a@b.ca')");
        old.update("INSERT INTO services (clinic_id, name) SELECT id, 'S' FROM clinics");
        old.update("""
                INSERT INTO waitlist_entries (clinic_id, service_id, patient_name, unsubscribe_token)
                SELECT clinic_id, id, 'P', 'token' FROM services""");
        old.update("""
                INSERT INTO slots (clinic_id, service_id, practitioner_name, starts_at, ends_at, status)
                SELECT clinic_id, id, 'D', '2027-01-15 14:00:00', '2027-01-15 15:00:00', 'OPEN' FROM services""");
        old.update("""
                INSERT INTO slot_offers (slot_id, waitlist_entry_id, token, expires_at)
                SELECT s.id, e.id, 'x', '2027-01-15 12:30:00' FROM slots s, waitlist_entries e""");

        Flyway.configure().dataSource(url, "sa", "").load().migrate();

        assertThat(old.queryForObject("SELECT COUNT(*) FROM slot_offers", Integer.class)).isEqualTo(1);
        assertThat(old.queryForObject("SELECT COUNT(*) FROM notification_outbox", Integer.class)).isZero();
        assertThat(old.queryForObject("SELECT COUNT(*) FROM contact_send_locks", Integer.class)).isEqualTo(4096);
    }

    private static String date(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        return value == null ? "-" : value.substring(0, 10);
    }

    @ParameterizedTest
    @ValueSource(strings = {"stripe_customer_id", "stripe_subscription_id", "calendar_feed_token"})
    void externalIdentifiersAreUniqueButOptional(String column) {
        jdbc.update("DELETE FROM clinics");
        try {
            String insert = "INSERT INTO clinics (name, slug, contact_email, " + column + ") VALUES ('A', ?, 'a@b.ca', ?)";
            jdbc.update(insert, "sans-stripe-1", null);
            jdbc.update(insert, "sans-stripe-2", null);
            jdbc.update(insert, "stripe-1", "id_1");

            assertThatThrownBy(() -> jdbc.update(insert, "stripe-2", "id_1"))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbc.update("DELETE FROM clinics");
        }
    }

    /** Clinics registered under V1 get the same trial as new ones, instead of losing slot cancellation. */
    @Test
    void v2GrantsATrialToExistingClinics() {
        String url = "jdbc:h2:mem:migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;"
                + "DB_CLOSE_DELAY=-1;TIME ZONE=UTC";
        JdbcTemplate old = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        Flyway.configure().dataSource(url, "sa", "").target("1").load().migrate();
        old.update("INSERT INTO clinics (name, slug, contact_email) VALUES ('A', 'a', 'a@b.ca')");

        Flyway.configure().dataSource(url, "sa", "").load().migrate();

        assertThat(old.queryForMap("SELECT subscription_plan, subscription_status FROM clinics"))
                .containsEntry("subscription_plan", "TRIAL").containsEntry("subscription_status", "TRIALING");
        Instant trialEndsAt = old.queryForObject("SELECT trial_ends_at FROM clinics", LocalDateTime.class)
                .toInstant(ZoneOffset.UTC);
        assertThat(trialEndsAt).isCloseTo(Instant.now().plus(14, ChronoUnit.DAYS), within(1, ChronoUnit.MINUTES));
    }

    /** Column name to IS_NULLABLE. */
    private Map<String, String> columnsOf(String table) {
        return jdbc.query("""
                SELECT LOWER(column_name) AS name, is_nullable FROM information_schema.columns
                WHERE table_schema = SCHEMA() AND table_name = ?
                """, rs -> {
                    Map<String, String> columns = new HashMap<>();
                    while (rs.next()) {
                        columns.put(rs.getString(1), rs.getString(2));
                    }
                    return columns;
                }, table);
    }

    /** Index name to its columns, in order. From the JDBC metadata, which H2 and MySQL both provide. */
    private Map<String, List<String>> indexColumnsOf(String table) {
        return jdbc.execute((ConnectionCallback<Map<String, List<String>>>) connection -> {
            Map<String, List<String>> indexes = new HashMap<>();
            // Sorted by index name, then by position in the index.
            try (ResultSet rs = connection.getMetaData()
                    .getIndexInfo(connection.getCatalog(), connection.getSchema(), table, false, true)) {
                while (rs.next()) {
                    String column = rs.getString("COLUMN_NAME");
                    if (column != null) {
                        indexes.computeIfAbsent(rs.getString("INDEX_NAME").toLowerCase(Locale.ROOT),
                                name -> new ArrayList<>()).add(column.toLowerCase(Locale.ROOT));
                    }
                }
            }
            return indexes;
        });
    }

    @Test
    void createsTheTables() {
        assertThat(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = SCHEMA()",
                String.class))
                .contains("clinics", "users", "services", "waitlist_entries", "slots", "slot_offers",
                        "staff_invitations", "audit_logs", "demo_session_daily", "sms_dispatches",
                        "notification_outbox", "contact_send_locks", "inbound_opt_outs", "contact_suppressions");
    }

    @Test
    void v11CreatesContactSuppressionsWithUniqueGlobalSms() {
        assertThat(columnsOf("contact_suppressions")).containsExactlyInAnyOrderEntriesOf(Map.of(
                "id", "NO",
                "clinic_id", "YES",
                "scope_clinic_id", "NO",
                "channel", "NO",
                "contact_hash", "NO",
                "source", "NO",
                "created_at", "NO"));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.table_constraints
                WHERE table_schema = SCHEMA() AND table_name = 'contact_suppressions'
                    AND constraint_type = 'FOREIGN KEY'""", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT datetime_precision FROM information_schema.columns WHERE table_schema = SCHEMA()
                    AND table_name = 'contact_suppressions' AND column_name = 'created_at'
                """, Integer.class)).isEqualTo(6);

        jdbc.update("DELETE FROM contact_suppressions");
        String hash = "a".repeat(64);
        String now = "2027-01-15 12:00:00.000000";
        jdbc.update("""
                INSERT INTO contact_suppressions (clinic_id, channel, contact_hash, source, created_at)
                VALUES (NULL, 'SMS', ?, 'TWILIO_WEBHOOK', ?)""", hash, now);
        // Global SMS uniqueness must reject a second NULL-clinic row with the same hash on H2, MySQL 8 and 9.7.4.
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO contact_suppressions (clinic_id, channel, contact_hash, source, created_at)
                VALUES (NULL, 'SMS', ?, 'TWILIO_WEBHOOK', ?)""", hash, now))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Email suppressions are per clinic: two clinics can store the same hash, one clinic cannot store it twice.
        jdbc.update("""
                INSERT INTO contact_suppressions (clinic_id, channel, contact_hash, source, created_at)
                VALUES (101, 'EMAIL', ?, 'PUBLIC_UNSUBSCRIBE', ?)""", hash, now);
        jdbc.update("""
                INSERT INTO contact_suppressions (clinic_id, channel, contact_hash, source, created_at)
                VALUES (102, 'EMAIL', ?, 'PUBLIC_UNSUBSCRIBE', ?)""", hash, now);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO contact_suppressions (clinic_id, channel, contact_hash, source, created_at)
                VALUES (101, 'EMAIL', ?, 'PUBLIC_UNSUBSCRIBE', ?)""", hash, now))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("DELETE FROM contact_suppressions");
    }

    @Test
    void v11BackfillsExistingOptOutsAndIsIdempotent() {
        String url = "jdbc:h2:mem:migration-v11-backfill;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1;TIME ZONE=UTC";
        JdbcTemplate db = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        Flyway.configure().dataSource(url, "sa", "").target("10").load().migrate();

        db.update("INSERT INTO clinics (name, slug, contact_email) VALUES ('A', 'a', 'a@b.ca')");
        long clinicId = db.queryForObject("SELECT id FROM clinics WHERE slug = 'a'", Long.class);
        db.update("INSERT INTO services (clinic_id, name, duration_minutes) VALUES (?, 'S', 30)", clinicId);
        long serviceId = db.queryForObject("SELECT id FROM services WHERE clinic_id = ?", Long.class, clinicId);
        db.update("""
                INSERT INTO waitlist_entries (clinic_id, service_id, patient_name, patient_email, patient_phone,
                    notify_channel, status, sms_opted_out_at, sms_last_opt_out_at, email_unsubscribed_at,
                    unsubscribe_token)
                VALUES (?, ?, 'Marie', '  Marie@Example.CA ', '(514) 555-0199', 'BOTH', 'WAITING',
                    '2027-01-10 10:00:00', '2027-01-10 10:00:00.123456', '2027-01-11 09:00:00', 'tok-1')""",
                clinicId, serviceId);
        // Active entry with no opt-out must not be backfilled.
        db.update("""
                INSERT INTO waitlist_entries (clinic_id, service_id, patient_name, patient_email, patient_phone,
                    notify_channel, status, unsubscribe_token)
                VALUES (?, ?, 'Paul', 'paul@example.ca', '+15145550188', 'BOTH', 'WAITING', 'tok-2')""",
                clinicId, serviceId);

        byte[] key = "012345678901234567890123456789012345678901234567".getBytes();
        runV11(db, new db.migration.V11__contact_suppressions(key));
        // Second run must be idempotent: no duplicate error, same 2 rows.
        runV11(db, new db.migration.V11__contact_suppressions(key));

        List<Map<String, Object>> rows = db.queryForList(
                "SELECT clinic_id, scope_clinic_id, channel, contact_hash, source FROM contact_suppressions ORDER BY channel");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).containsEntry("clinic_id", clinicId)
                .containsEntry("scope_clinic_id", clinicId)
                .containsEntry("channel", "EMAIL")
                .containsEntry("contact_hash", com.creneaulibre.backend.consent.ContactHasher.hmacHex(key, "marie@example.ca"))
                .containsEntry("source", "MIGRATION_BACKFILL");
        assertThat(rows.get(1)).containsEntry("clinic_id", null)
                .containsEntry("scope_clinic_id", 0L)
                .containsEntry("channel", "SMS")
                .containsEntry("contact_hash", com.creneaulibre.backend.consent.ContactHasher.hmacHex(key, "+15145550199"))
                .containsEntry("source", "MIGRATION_BACKFILL");
    }

    @Test
    void v11RefusesToBackfillWithoutAValidKey() {
        String url = "jdbc:h2:mem:migration-v11-nokey;MODE=MySQL;DATABASE_TO_LOWER=TRUE;"
                + "CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1;TIME ZONE=UTC";
        JdbcTemplate db = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        Flyway.configure().dataSource(url, "sa", "").target("10").load().migrate();

        db.update("INSERT INTO clinics (name, slug, contact_email) VALUES ('A', 'a', 'a@b.ca')");
        long clinicId = db.queryForObject("SELECT id FROM clinics WHERE slug = 'a'", Long.class);
        db.update("INSERT INTO services (clinic_id, name, duration_minutes) VALUES (?, 'S', 30)", clinicId);
        long serviceId = db.queryForObject("SELECT id FROM services WHERE clinic_id = ?", Long.class, clinicId);
        db.update("""
                INSERT INTO waitlist_entries (clinic_id, service_id, patient_name, patient_phone,
                    notify_channel, status, sms_opted_out_at, unsubscribe_token)
                VALUES (?, ?, 'Marie', '+15145550199', 'SMS', 'WAITING', '2027-01-10 10:00:00', 'tok-1')""",
                clinicId, serviceId);

        assertThatThrownBy(() -> runV11(db, new db.migration.V11__contact_suppressions(new byte[16])))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CONTACT_HASH_KEY");
    }

    private static void runV11(JdbcTemplate db, db.migration.V11__contact_suppressions migration) {
        db.execute((ConnectionCallback<Void>) connection -> {
            migration.migrate(new org.flywaydb.core.api.migration.Context() {
                @Override
                public org.flywaydb.core.api.configuration.Configuration getConfiguration() {
                    return null;
                }

                @Override
                public java.sql.Connection getConnection() {
                    return connection;
                }
            });
            return null;
        });
    }
}
