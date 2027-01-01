package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.creneaulibre.backend.IntegrationTest;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** What HikariCP logs with the configuration of the application (logback-spring.xml). */
@IntegrationTest
class HikariExceptionLogTest {

    private static final String SECRET = "zephira.quintelon@example.test";

    private final Logger hikari = (Logger) LoggerFactory.getLogger("com.zaxxer.hikari");
    private final Logger probe = (Logger) LoggerFactory.getLogger("com.zaxxer.hikari.pool.Probe");
    private final Level initialLevel = hikari.getLevel();
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void capture() {
        appender.start();
        hikari.addAppender(appender);
    }

    @AfterEach
    void restore() {
        hikari.detachAppender(appender);
        appender.stop();
        hikari.setLevel(initialLevel);
    }

    /** The real pool. SQLState 08xxx: the connection was lost while the query was running. */
    @Test
    void aBrokenConnectionIsLoggedWithoutTheMessageOfItsException() throws SQLException {
        Statement statement = mock(Statement.class);
        when(statement.executeUpdate(anyString())).thenThrow(new SQLException("Lost while saving " + SECRET, "08006", 7,
                new IllegalStateException("Refused: " + SECRET)));
        Connection connection = mock(Connection.class);
        when(connection.isValid(anyInt())).thenReturn(true);
        when(connection.createStatement()).thenReturn(statement);
        DataSource source = mock(DataSource.class);
        when(source.getConnection()).thenReturn(connection);
        HikariConfig config = new HikariConfig();
        config.setDataSource(source);
        config.setMaximumPoolSize(1);
        config.setPoolName("probe-pool");

        try (HikariDataSource pool = new HikariDataSource(config); Connection used = pool.getConnection()) {
            assertThatThrownBy(() -> used.createStatement().executeUpdate("UPDATE")).isInstanceOf(SQLException.class);
        }

        assertNothingLeaked();
        assertThat(events()).filteredOn(event -> event.getLevel() == Level.WARN).singleElement()
                .satisfies(event -> assertThat(event.getFormattedMessage()).contains("probe-pool",
                        "marked as broken because of SQLSTATE(08006), ErrorCode(7)", "\njava.sql.SQLException\n\tat ",
                        "\nCaused by: java.lang.IllegalStateException"));
    }

    /** Whatever the level and the way to give the exception. */
    @Test
    void noExceptionIsLoggedWithItsMessage() {
        hikari.setLevel(Level.TRACE);
        SQLException error = new SQLException(SECRET);
        probe.error("housekeeping", error);
        probe.warn("{} failed", "pool", error);
        probe.info("{} failed ({})", "pool", 3, error);
        probe.debug("failed: {}", (Object) error);
        probe.trace("{} then {}", error, "pool");
        probe.error((String) null, error);

        assertNothingLeaked();
        assertThat(events()).extracting(ILoggingEvent::getLevel).containsExactly(
                Level.ERROR, Level.WARN, Level.INFO, Level.DEBUG, Level.TRACE, Level.ERROR);
        assertThat(events()).allSatisfy(event ->
                assertThat(event.getFormattedMessage()).contains("java.sql.SQLException"));
        assertThat(events().get(2).getFormattedMessage()).startsWith("pool failed (3)\njava.sql.SQLException\n\tat ");
    }

    @Test
    void theConfiguredLevelAndTheOtherEventsAreUnchanged() {
        hikari.setLevel(Level.WARN);
        probe.info("denied", new SQLException(SECRET));
        probe.info("denied");
        probe.warn("{} is empty", "pool");

        assertThat(events()).extracting(ILoggingEvent::getFormattedMessage).containsExactly("pool is empty");
    }

    /** A copy: the threads of the pools of the other tests may log meanwhile. */
    private List<ILoggingEvent> events() {
        return List.copyOf(appender.list).stream()
                .filter(event -> event.getLoggerName().equals(probe.getName())
                        || event.getFormattedMessage().startsWith("probe-pool")).toList();
    }

    private void assertNothingLeaked() {
        assertThat(events()).isNotEmpty().allSatisfy(event -> {
            assertThat(event.getFormattedMessage()).doesNotContain(SECRET);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }
}
