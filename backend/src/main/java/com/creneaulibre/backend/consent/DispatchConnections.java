package com.creneaulibre.backend.consent;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.support.SQLExceptionSubclassTranslator;
import org.springframework.stereotype.Component;

/**
 * Connections of its own for what must be committed while the lock of a contact is held, during a sending. With the
 * ones of the application, a peak of requests that takes them all would make the sending wait, and the opt-outs of this
 * contact with it. Those opt-outs hold no connection while they wait, but the other messages to the same contact do.
 *
 * <p>Only for statements on sms_dispatches that need no lock on waitlist_entries: an UPDATE of another column than the
 * foreign key, or a DELETE, but no INSERT. They take a few milliseconds and wait for nobody, so two connections are
 * enough for all the threads.
 *
 * <p>Not a bean of type DataSource, which would replace the one of the application.
 */
@Component
class DispatchConnections {

    private static final int SIZE = 2;

    /** Shorter than by default: the lock of the contact is held meanwhile. */
    private static final long CONNECTION_TIMEOUT_MS = 5_000;

    private final HikariDataSource pool;

    DispatchConnections(DataSourceProperties properties) {
        // Connects at the first use only.
        pool = properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
        pool.setPoolName("sms-dispatches");
        pool.setMaximumPoolSize(SIZE);
        pool.setMinimumIdle(0);
        pool.setConnectionTimeout(CONNECTION_TIMEOUT_MS);
    }

    /**
     * Committed on return. Without JdbcTemplate: it would keep the connection until the end of the transaction that holds
     * the lock, and so during the call to the provider.
     *
     * @return the number of rows that changed
     */
    int update(String sql, Object... values) {
        try (Connection connection = pool.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            return statement.executeUpdate();
        } catch (SQLException e) {
            DataAccessException translated = new SQLExceptionSubclassTranslator().translate("sms_dispatches", sql, e);
            throw translated == null ? new UncategorizedSQLException("sms_dispatches", sql, e) : translated;
        }
    }

    @PreDestroy
    void close() {
        pool.close();
    }
}
