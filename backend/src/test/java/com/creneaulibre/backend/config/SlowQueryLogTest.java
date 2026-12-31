package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.creneaulibre.backend.IntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import java.util.concurrent.TimeUnit;
import org.hibernate.engine.jdbc.spi.JdbcServices;
import org.hibernate.engine.jdbc.spi.SqlStatementLogger;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.engine.spi.SessionImplementor;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** As if an operator had enabled the log of the slow queries, with the current name of the property and the old one. */
@IntegrationTest
@TestPropertySource(properties = {"spring.jpa.properties.hibernate.log_slow_query=1",
        "spring.jpa.properties.hibernate.session.events.log.LOG_QUERIES_SLOWER_THAN_MS=1",
        "spring.datasource.hikari.maximum-pool-size=4"})
class SlowQueryLogTest {

    private static final String QUERY = "SELECT * FROM users WHERE email = 'zephira.quintelon@example.test'";

    @Autowired
    private EntityManagerFactory factory;

    @Test
    void aSlowQueryIsNotLoggedWithItsValues() {
        SessionFactoryImplementor hibernate = factory.unwrap(SessionFactoryImplementor.class);
        // The one that Hibernate calls after each query.
        SqlStatementLogger statements =
                hibernate.getServiceRegistry().requireService(JdbcServices.class).getSqlStatementLogger();
        Logger logger = (Logger) LoggerFactory.getLogger("org.hibernate.SQL_SLOW");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try (SessionImplementor session = (SessionImplementor) hibernate.openSession()) {
            long anHourAgo = System.nanoTime() - TimeUnit.HOURS.toNanos(1);
            statements.logSlowQuery(QUERY, anHourAgo, session.getJdbcSessionContext());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage).isEmpty();
        assertThat(statements.getLogSlowQuery()).isZero();
    }
}
