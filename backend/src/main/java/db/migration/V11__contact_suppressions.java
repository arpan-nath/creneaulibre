package db.migration;

import com.creneaulibre.backend.consent.ContactHasher;
import com.creneaulibre.backend.domain.ContactNormalizer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * V11: Keyed-hash suppression list ({@code contact_suppressions}) for Law 25 erasure (issue #27).
 *
 * <p>Stores HMAC-SHA256 hashes of normalized opted-out contacts so that removed waitlist entries can always erase
 * {@code patient_phone} and {@code patient_email} without ever losing an opt-out. Global SMS suppressions have
 * {@code clinic_id IS NULL} and {@code scope_clinic_id = 0}; email suppressions are scoped to their clinic.
 *
 * <p>No foreign key (MySQL 9.7.4 bug #121880, and clinic deletion must never lift an SMS opt-out). Runs on H2, MySQL 8
 * and MySQL 9.7.4. Each DDL and backfill step is idempotent so {@code flyway repair} followed by a restart finishes
 * cleanly. Applying this migration in production requires Arpan's green light and a database backup.
 */
public class V11__contact_suppressions extends BaseJavaMigration {

    private static final String TABLE = "contact_suppressions";
    private static final String BACKFILL_SOURCE = "MIGRATION_BACKFILL";

    private final byte[] explicitKey;

    public V11__contact_suppressions() {
        this.explicitKey = null;
    }

    /** For backfill tests that pass a fixed key directly without mutating process environment. */
    public V11__contact_suppressions(byte[] key) {
        this.explicitKey = key;
    }

    @Override
    public void migrate(Context context) throws SQLException {
        Connection connection = context.getConnection();
        createTable(connection);
        ensureUniqueConstraint(connection);
        backfill(connection);
    }

    private static void createTable(Connection connection) throws SQLException {
        if (tableExists(connection)) {
            return;
        }
        String generated = isH2(connection)
                ? "BIGINT GENERATED ALWAYS AS (COALESCE(clinic_id, 0)) NOT NULL"
                : "BIGINT GENERATED ALWAYS AS (COALESCE(clinic_id, 0)) STORED NOT NULL";
        execute(connection, """
                CREATE TABLE contact_suppressions (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  clinic_id BIGINT NULL,
                  scope_clinic_id %s,
                  channel VARCHAR(16) NOT NULL,
                  contact_hash CHAR(64) NOT NULL,
                  source VARCHAR(32) NOT NULL,
                  created_at DATETIME(6) NOT NULL,
                  CONSTRAINT uk_contact_suppressions_scope UNIQUE (channel, scope_clinic_id, contact_hash)
                )""".formatted(generated));
    }

    private static void ensureUniqueConstraint(Connection connection) throws SQLException {
        if (!constraintExists(connection, "uk_contact_suppressions_scope")) {
            execute(connection, """
                    ALTER TABLE contact_suppressions
                    ADD CONSTRAINT uk_contact_suppressions_scope UNIQUE (channel, scope_clinic_id, contact_hash)""");
        }
    }

    private void backfill(Connection connection) throws SQLException {
        List<PendingSuppression> pending = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT patient_phone, sms_opted_out_at, sms_last_opt_out_at
                FROM waitlist_entries
                WHERE sms_opted_out_at IS NOT NULL AND patient_phone IS NOT NULL""");
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                String normalized = ContactNormalizer.phone(rs.getString(1));
                if (normalized != null) {
                    Instant at = readInstant(rs, 3);
                    if (at == null) {
                        at = readInstant(rs, 2);
                    }
                    pending.add(new PendingSuppression(null, "SMS", normalized, at));
                }
            }
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT clinic_id, patient_email, email_unsubscribed_at
                FROM waitlist_entries
                WHERE email_unsubscribed_at IS NOT NULL AND patient_email IS NOT NULL""");
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                long clinicId = rs.getLong(1);
                String normalized = ContactNormalizer.email(rs.getString(2));
                if (normalized != null) {
                    Instant at = readInstant(rs, 3);
                    pending.add(new PendingSuppression(clinicId, "EMAIL", normalized, at));
                }
            }
        }
        if (pending.isEmpty()) {
            return;
        }
        byte[] key = resolveKey();
        for (PendingSuppression row : pending) {
            String hash = ContactHasher.hmacHex(key, row.normalizedContact());
            upsert(connection, row.clinicId(), row.channel(), hash, row.createdAt());
        }
    }

    private byte[] resolveKey() {
        if (explicitKey != null) {
            if (explicitKey.length < ContactHasher.MIN_KEY_BYTES) {
                throw new IllegalStateException("CONTACT_HASH_KEY must decode to at least "
                        + ContactHasher.MIN_KEY_BYTES + " bytes");
            }
            return explicitKey;
        }
        String raw = System.getenv("CONTACT_HASH_KEY");
        if (raw == null || raw.isBlank()) {
            raw = System.getProperty("CONTACT_HASH_KEY");
        }
        try {
            return ContactHasher.decodeKey(raw);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(
                    "CONTACT_HASH_KEY is required to backfill existing opt-outs into contact_suppressions", e);
        }
    }

    private static void upsert(Connection connection, Long clinicId, String channel, String hash, Instant createdAt)
            throws SQLException {
        long scope = clinicId == null ? 0L : clinicId;
        LocalDateTime at = LocalDateTime.ofInstant(createdAt.truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
        Instant existing = null;
        try (PreparedStatement select = connection.prepareStatement("""
                SELECT created_at FROM contact_suppressions
                WHERE channel = ? AND scope_clinic_id = ? AND contact_hash = ? LIMIT 1""")) {
            select.setString(1, channel);
            select.setLong(2, scope);
            select.setString(3, hash);
            try (ResultSet rs = select.executeQuery()) {
                if (rs.next()) {
                    existing = readInstant(rs, 1);
                }
            }
        }
        if (existing != null) {
            if (createdAt.truncatedTo(ChronoUnit.MICROS).isAfter(existing)) {
                try (PreparedStatement update = connection.prepareStatement("""
                        UPDATE contact_suppressions SET created_at = ?
                        WHERE channel = ? AND scope_clinic_id = ? AND contact_hash = ?""")) {
                    update.setObject(1, at);
                    update.setString(2, channel);
                    update.setLong(3, scope);
                    update.setString(4, hash);
                    update.executeUpdate();
                }
            }
            return;
        }
        try (PreparedStatement insert = connection.prepareStatement("""
                INSERT INTO contact_suppressions (clinic_id, channel, contact_hash, source, created_at)
                VALUES (?, ?, ?, ?, ?)""")) {
            if (clinicId == null) {
                insert.setNull(1, Types.BIGINT);
            } else {
                insert.setLong(1, clinicId);
            }
            insert.setString(2, channel);
            insert.setString(3, hash);
            insert.setString(4, BACKFILL_SOURCE);
            insert.setObject(5, at);
            insert.executeUpdate();
        }
    }

    private static Instant readInstant(ResultSet rs, int index) throws SQLException {
        LocalDateTime ldt = rs.getObject(index, LocalDateTime.class);
        if (ldt != null) {
            return ldt.toInstant(ZoneOffset.UTC);
        }
        Timestamp ts = rs.getTimestamp(index);
        return ts == null ? null : ts.toInstant();
    }

    private static boolean tableExists(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = ? AND LOWER(table_name) = ?""")) {
            statement.setString(1, currentSchema(connection));
            statement.setString(2, TABLE);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    private static boolean constraintExists(Connection connection, String name) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT COUNT(*) FROM information_schema.table_constraints
                WHERE table_schema = ? AND LOWER(table_name) = ? AND LOWER(constraint_name) = ?""")) {
            statement.setString(1, currentSchema(connection));
            statement.setString(2, TABLE);
            statement.setString(3, name.toLowerCase(Locale.ROOT));
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    private static String currentSchema(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT SCHEMA()")) {
            rs.next();
            return rs.getString(1);
        }
    }

    private static boolean isH2(Connection connection) throws SQLException {
        String product = connection.getMetaData().getDatabaseProductName();
        return product != null && product.toUpperCase(Locale.ROOT).contains("H2");
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private record PendingSuppression(Long clinicId, String channel, String normalizedContact, Instant createdAt) {
    }
}
