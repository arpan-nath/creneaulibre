package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.creneaulibre.backend.IntegrationTest;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.SQLWarning;
import java.sql.Statement;
import java.util.List;
import org.hibernate.engine.jdbc.spi.SqlExceptionHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

/**
 * What the real SqlExceptionHelper of Hibernate logs with the configuration of the application (logback-spring.xml).
 * NoPatientPiiInLogsGuardTest checks it with real errors of the database.
 */
@IntegrationTest
class SqlErrorLogTest {

    private static final String SECRET = "zephira.quintelon@example.test";

    private final Logger logger = (Logger) LoggerFactory.getLogger(SqlExceptionHelper.class);
    private final Level initialLevel = logger.getLevel();
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final SqlExceptionHelper hibernate = new SqlExceptionHelper(true);

    @BeforeEach
    void capture() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void restore() {
        logger.detachAppender(appender);
        appender.stop();
        logger.setLevel(initialLevel);
    }

    @Test
    void anErrorKeepsItsTypeItsCodeAndItsStateButNotItsMessage() {
        hibernate.logExceptions(duplicate(), "could not execute statement");

        assertThat(errors()).containsExactly("SQL Error: 1062, SQLState: 23000, type: " + DUPLICATE_TYPE);
        assertNothingLeaked();
    }

    @Test
    void eachErrorOfAChainIsLogged() {
        SQLException first = duplicate();
        first.setNextException(new SQLException("Refused: " + SECRET, "22001", 1406));

        hibernate.logExceptions(first, null);

        assertThat(errors()).containsExactly("SQL Error: 1062, SQLState: 23000, type: " + DUPLICATE_TYPE,
                "SQL Error: 1406, SQLState: 22001, type: java.sql.SQLException");
        assertNothingLeaked();
    }

    /** A driver is free to put anything in it. */
    @Test
    void aStateThatIsNotOneIsNotLogged() {
        hibernate.logExceptions(new SQLException("Refused", SECRET, 7), null);
        hibernate.logExceptions(new SQLException("Refused", null, 8), null);

        assertThat(errors()).containsExactly("SQL Error: 7, SQLState: invalid, type: java.sql.SQLException",
                "SQL Error: 8, SQLState: null, type: java.sql.SQLException");
        assertNothingLeaked();
    }

    @Test
    void aWarningKeepsItsCodeButNotItsMessage() {
        hibernate.walkWarnings(new SQLWarning("Truncated: " + SECRET, "01000", 1265),
                SqlExceptionHelper.STANDARD_WARNING_HANDLER);

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .containsExactly("SQL Warning Code: 1265, SQLState: 01000");
        assertThat(appender.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN);
    }

    @Test
    void anyOtherMessageOfThisLoggerIsDenied() {
        logger.setLevel(Level.TRACE);
        logger.error(SECRET);
        logger.error("SQL Error: 1062, SQLState: 23000 " + SECRET);
        logger.error("SQL Error: 1062, SQLState: 23000\n" + SECRET);
        logger.error("SQL Error: 1062, SQLState: 23000", new SQLException(SECRET));
        logger.warn("Refused {}", SECRET);
        logger.info(SECRET);
        logger.debug(SECRET);
        logger.trace(SECRET);

        assertThat(appender.list).isEmpty();
    }

    /** Without a message, an event is not a mere question about the level, such as isDebugEnabled(). */
    @Test
    void anExceptionWithoutAnyMessageIsDenied() {
        logger.setLevel(Level.TRACE);
        SQLException error = duplicate();
        logger.error((String) null, error);
        logger.warn((String) null, error);
        logger.info((String) null, error);
        logger.debug((String) null, error);
        logger.trace((String) null, error);
        logger.error((String) null, (Object) error);
        logger.debug((String) null, 1062, "23000", error);

        assertThat(appender.list).isEmpty();
        // The question itself is still answered: Hibernate then gives the type of the error.
        logger.setLevel(Level.ERROR);
        assertThat(logger.isDebugEnabled()).isTrue();
    }

    /** SLF4J logs the last argument with its message and its stack trace if it is an exception. */
    @Test
    void anExceptionGivenAsAnArgumentIsDenied() {
        logger.setLevel(Level.TRACE);
        SQLException error = duplicate();
        String codes = "SQL Error: 1062, SQLState: 23000";
        logger.error(codes, (Object) error);
        logger.warn(codes, 1062, error);
        logger.info(codes, 1062, "23000", error);
        logger.debug(codes, 1062, "23000", error);
        // Even with the format of the filter itself.
        logger.error("SQL Error: {}, SQLState: {}, type: {}", 1062, "23000", error);
        logger.error("SQL Error: {}, SQLState: {}, type: {}", 1062, "23000", "type", error);

        assertThat(appender.list).isEmpty();
    }

    /** Hibernate only mentions them at DEBUG: the query itself succeeded. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"TRACE", "DEBUG", "ERROR"})
    void warningsThatCannotBeReadOrClearedAreNotErrors(String level) throws SQLException {
        logger.setLevel(level == null ? null : Level.valueOf(level));
        Connection connection = mock(Connection.class);
        doThrow(duplicate()).when(connection).getWarnings();
        doThrow(duplicate()).when(connection).clearWarnings();
        Statement statement = mock(Statement.class);
        doThrow(duplicate()).when(statement).getWarnings();
        doThrow(duplicate()).when(statement).clearWarnings();

        hibernate.logAndClearWarnings(connection);
        hibernate.logAndClearWarnings(statement);

        verify(connection).clearWarnings();
        verify(statement).clearWarnings();
        assertThat(appender.list).isEmpty();
    }

    /** The choice of an operator, never the one of this application: nothing is logged, and nothing fails. */
    @Test
    void theLoggerCanStillBeTurnedOff() {
        logger.setLevel(Level.OFF);

        hibernate.logExceptions(duplicate(), "could not execute statement");

        assertThat(appender.list).isEmpty();
    }

    private static final String DUPLICATE_TYPE = SQLIntegrityConstraintViolationException.class.getName();

    private static SQLException duplicate() {
        return new SQLIntegrityConstraintViolationException("Duplicate entry '" + SECRET + "'", "23000", 1062);
    }

    private List<String> errors() {
        return appender.list.stream().filter(event -> event.getLevel() == Level.ERROR)
                .map(ILoggingEvent::getFormattedMessage).toList();
    }

    private void assertNothingLeaked() {
        assertThat(appender.list).allSatisfy(event -> {
            assertThat(event.getFormattedMessage()).doesNotContain(SECRET);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }
}
