package com.creneaulibre.backend.consent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Bounds of the small pool that commits the dispatches during a sending: it adds to the connections of each instance, and
 * a STOP waits while a sending waits for it. Whether it is needed is proven by OptOutRaceTest.
 */
class DispatchConnectionsTest {

    private final DispatchConnections connections = connections();
    private final HikariDataSource pool = (HikariDataSource) ReflectionTestUtils.getField(connections, "pool");

    private static DispatchConnections connections() {
        DataSourceProperties properties = new DataSourceProperties();
        properties.setUrl("jdbc:h2:mem:dispatch-connections;MODE=MySQL");
        properties.setUsername("sa");
        properties.setPassword("");
        return new DispatchConnections(properties);
    }

    @AfterEach
    void close() {
        connections.close();
    }

    /** The values of docs/decisions.md: 18 + 2 connections per instance. */
    @Test
    void keepsTwoConnectionsAtMostAndNoneWhenIdle() {
        assertThat(pool.getMaximumPoolSize()).isEqualTo(2);
        assertThat(pool.getMinimumIdle()).isZero();
        assertThat(pool.getConnectionTimeout()).isEqualTo(5_000);
    }

    /** Observed, not only configured. */
    @Test
    void givesUpAfterFiveSecondsWithoutAConnection() throws Exception {
        try (Connection first = pool.getConnection(); Connection second = pool.getConnection()) {
            assertThat(first).isNotSameAs(second);
            long start = System.nanoTime();

            assertThatThrownBy(() -> connections.update("SELECT 1")).isInstanceOf(DataAccessException.class);

            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .isBetween(Duration.ofMillis(4_900), Duration.ofMillis(7_000));
        }
    }
}
