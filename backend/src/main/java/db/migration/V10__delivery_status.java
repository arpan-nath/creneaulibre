package db.migration;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * V10: Twilio delivery status tracking on notification_outbox (Loop 3).
 *
 * <p>Adds the provider message id (SID), the monotonic delivery status, the accept and delivery timestamps (microsecond
 * precision, UTC), the provider error code, and the bookkeeping of the delivery status reconciliation. {@code created_at}
 * becomes DATETIME(6), so that the latency is measured from the creation of the row, to the microsecond.
 *
 * <p>No new foreign key (MySQL 9.7.4 bug #121880). Runs on H2, MySQL 8 and MySQL 9.7.4. Applying it in production
 * requires Arpan's green light.
 *
 * <p>MySQL commits each DDL statement on its own: a failure in the middle leaves the previous statements applied, and
 * Flyway marks the migration as failed. Each step therefore first checks {@code information_schema} and is skipped if it
 * is already done, so that {@code flyway repair} followed by a new start finishes the migration without error. A Java
 * migration, because H2 in MySQL mode does not accept MySQL's {@code PREPARE} of a statement built in a variable.
 */
public class V10__delivery_status extends BaseJavaMigration {

    private static final String TABLE = "notification_outbox";

    @Override
    public void migrate(Context context) throws SQLException {
        Connection connection = context.getConnection();
        addColumn(connection, "provider_message_id", "VARCHAR(64) NULL");
        // ACCEPTED, SENT, DELIVERED, UNDELIVERED or FAILED.
        addColumn(connection, "delivery_status", "VARCHAR(16) NULL");
        addColumn(connection, "provider_accepted_at", "DATETIME(6) NULL");
        addColumn(connection, "delivered_at", "DATETIME(6) NULL");
        // Sanitized provider error code (e.g. Twilio ErrorCode 30003); never a message body or phone number.
        addColumn(connection, "delivery_error_code", "VARCHAR(16) NULL");
        // Last time the reconciliation asked Twilio about the message.
        addColumn(connection, "delivery_checked_at", "DATETIME(6) NULL");
        // Set when the reconciliation gave up, after the end of the offer + 15 minutes, without a final status.
        addColumn(connection, "delivery_unresolved_at", "DATETIME(6) NULL");
        // Lease of the instance that is checking the row, so that two instances do not ask Twilio about the same SID.
        addColumn(connection, "delivery_claimed_until", "DATETIME(6) NULL");
        // Multiple NULLs are allowed by UNIQUE.
        if (!exists(connection, """
                SELECT COUNT(*) FROM information_schema.table_constraints
                WHERE table_schema = ? AND LOWER(table_name) = ? AND LOWER(constraint_name) = ?""",
                "uk_outbox_provider_message_id")) {
            execute(connection, "ALTER TABLE notification_outbox"
                    + " ADD CONSTRAINT uk_outbox_provider_message_id UNIQUE (provider_message_id)");
        }
        addIndex(connection, "idx_outbox_sms_latency", "channel, delivery_status, delivered_at");
        addIndex(connection, "idx_outbox_delivery_reconcile", "channel, status, delivery_status");
        // Covers the filter of the latency stats: channel = 'SMS' AND created_at >= ?.
        addIndex(connection, "idx_outbox_sms_created", "channel, created_at");
        if (!exists(connection, """
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema = ? AND LOWER(table_name) = ? AND LOWER(column_name) = ?
                  AND datetime_precision = 6""", "created_at")) {
            // Changing the precision keeps the stored values.
            execute(connection, "ALTER TABLE notification_outbox"
                    + " MODIFY COLUMN created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)");
        }
    }

    private static void addColumn(Connection connection, String column, String definition) throws SQLException {
        if (!exists(connection, """
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema = ? AND LOWER(table_name) = ? AND LOWER(column_name) = ?""", column)) {
            execute(connection, "ALTER TABLE notification_outbox ADD COLUMN " + column + " " + definition);
        }
    }

    /** information_schema.statistics is MySQL only: the JDBC metadata works on H2 as well. */
    private static void addIndex(Connection connection, String index, String columns) throws SQLException {
        DatabaseMetaData meta = connection.getMetaData();
        try (ResultSet indexes = meta.getIndexInfo(connection.getCatalog(), schema(connection), meta.storesUpperCaseIdentifiers()
                ? TABLE.toUpperCase(java.util.Locale.ROOT) : TABLE, false, false)) {
            while (indexes.next()) {
                String name = indexes.getString("INDEX_NAME");
                if (name != null && name.equalsIgnoreCase(index)) {
                    return;
                }
            }
        }
        execute(connection, "CREATE INDEX " + index + " ON notification_outbox (" + columns + ")");
    }

    private static boolean exists(Connection connection, String sql, String name) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setString(1, schema(connection));
            query.setString(2, TABLE);
            query.setString(3, name);
            try (ResultSet rows = query.executeQuery()) {
                return rows.next() && rows.getLong(1) > 0;
            }
        }
    }

    private static String schema(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT DATABASE()")) {
            rows.next();
            String database = rows.getString(1);
            // MySQL: DATABASE() is the schema. H2 in MySQL mode: DATABASE() is the database name, and the schema is PUBLIC.
            String schema = connection.getSchema();
            return schema == null || schema.isBlank() ? database : schema;
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
