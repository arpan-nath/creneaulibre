package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;

/** What is answered as 503 SERVICE_BUSY, and what stays an unexpected error. */
class ConnectionFailuresTest {

    static Stream<RuntimeException> aPoolTimeoutIsRecognizedWhoeverAskedForTheConnection() {
        // As HikariCP writes it: HikariPoolTimeoutTest checks it on a real pool.
        SQLTransientConnectionException timeout = new SQLTransientConnectionException("HikariPool-1 - Connection is not "
                + "available, request timed out after 3000ms (total=18, active=18, idle=0, waiting=3)");
        return Stream.of(new CannotCreateTransactionException("x", timeout),
                new CannotGetJdbcConnectionException("x", timeout), new DataAccessResourceFailureException("x", timeout),
                new JpaSystemException(new IllegalStateException("x", timeout)));
    }

    @ParameterizedTest
    @MethodSource
    void aPoolTimeoutIsRecognizedWhoeverAskedForTheConnection(RuntimeException error) {
        assertThat(ConnectionFailures.isPoolTimeout(error)).isTrue();
        assertThat(ConnectionFailures.isConnectionFailure(error)).isTrue();
    }

    /** The request may have been processed: trying again in two seconds is not the right advice. */
    @Test
    void aLostConnectionIsNotAPoolTimeout() {
        RuntimeException lost = new DataAccessResourceFailureException("x", new SQLNonTransientConnectionException("x"));

        assertThat(ConnectionFailures.isPoolTimeout(lost)).isFalse();
        assertThat(ConnectionFailures.isConnectionFailure(lost)).isTrue();
    }

    /** The driver throws the same type: the service is not overloaded, its database is unreachable. */
    @Test
    void aTransientErrorOfTheDriverIsNotAPoolTimeout() {
        RuntimeException refused = new CannotCreateTransactionException("x", new SQLTransientConnectionException(
                "Communications link failure"));

        assertThat(ConnectionFailures.isPoolTimeout(refused)).isFalse();
        assertThat(ConnectionFailures.isConnectionFailure(refused)).isTrue();
    }

    /** The pool times out as well when it cannot open any connection: it then gives the reason as the cause. */
    @Test
    void aPoolThatCannotConnectIsNotAPoolTimeout() {
        SQLTransientConnectionException timeout = new SQLTransientConnectionException("HikariPool-1 - Connection is not "
                + "available, request timed out after 3000ms (total=0, active=0, idle=0, waiting=0)", "08S01",
                new SQLNonTransientConnectionException("Connection refused"));

        assertThat(ConnectionFailures.isPoolTimeout(new CannotCreateTransactionException("x", timeout))).isFalse();
        assertThat(ConnectionFailures.isConnectionFailure(timeout)).isTrue();
    }

    @Test
    void anErrorIsNeverAPoolTimeout() {
        SQLTransientConnectionException timeout = new SQLTransientConnectionException("request timed out after 3000ms");
        timeout.initCause(new OutOfMemoryError("planted"));

        assertThat(ConnectionFailures.isPoolTimeout(new CannotCreateTransactionException("x", timeout))).isFalse();
    }

    @Test
    void otherFailuresAreNotAboutTheConnections() {
        RuntimeException conflict = new CannotAcquireLockException("x", new SQLException("x"));

        assertThat(ConnectionFailures.isPoolTimeout(conflict)).isFalse();
        assertThat(ConnectionFailures.isConnectionFailure(conflict)).isFalse();
    }
}
