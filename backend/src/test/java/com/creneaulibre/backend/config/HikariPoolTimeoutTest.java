package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.net.ServerSocket;
import java.sql.Connection;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.CannotCreateTransactionException;

/** What the real HikariCP throws, since ConnectionFailures reads its message: to be looked at after an upgrade. */
class HikariPoolTimeoutTest {

    @Test
    void anExhaustedPoolIsAPoolTimeout() throws Exception {
        try (HikariDataSource pool = pool("jdbc:h2:mem:hikari-pool-timeout"); Connection only = pool.getConnection()) {
            assertThat(only.isValid(1)).isTrue();

            Throwable timeout = catchThrowable(pool::getConnection);

            assertThat(ConnectionFailures.isPoolTimeout(new CannotCreateTransactionException("x", timeout))).isTrue();
        }
    }

    /** Same exception of HikariCP, after the same time, but trying again in two seconds would not help. */
    @Test
    void aRefusedConnectionIsNot() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        try (HikariDataSource pool = pool("jdbc:mysql://127.0.0.1:" + closedPort + "/absent")) {
            Throwable refused = catchThrowable(pool::getConnection);

            assertThat(refused).isInstanceOf(java.sql.SQLTransientConnectionException.class);
            assertThat(ConnectionFailures.isPoolTimeout(new CannotCreateTransactionException("x", refused))).isFalse();
            assertThat(ConnectionFailures.isConnectionFailure(refused)).isTrue();
        }
    }

    private static HikariDataSource pool(String url) {
        HikariDataSource pool = new HikariDataSource();
        pool.setJdbcUrl(url);
        pool.setUsername("sa");
        pool.setPassword("");
        pool.setMaximumPoolSize(1);
        pool.setConnectionTimeout(500);
        // Otherwise the first use fails at once, without any timeout.
        pool.setInitializationFailTimeout(-1);
        return pool;
    }
}
