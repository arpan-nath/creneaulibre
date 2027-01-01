package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.read.ListAppender;
import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.repository.ClinicRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;

/** The logging configuration of the application (logback-spring.xml), as loaded by Spring Boot. */
@IntegrationTest
class FrameworkLogLevelFloorTest {

    private static final String BIND = "org.hibernate.orm.jdbc.bind";

    private final LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
    private final Logger root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    /** The level is null when inherited. */
    private final Map<Logger, Level> initialLevels = new HashMap<>();

    /** The one that applies the logging.level.* properties and the LOGGING_LEVEL_* variables. */
    @Autowired
    private LoggingSystem logging;

    @Autowired
    private ClinicRepository clinics;

    @BeforeEach
    void capture() {
        appender.start();
        root.addAppender(appender);
    }

    @AfterEach
    void restore() {
        root.detachAppender(appender);
        appender.stop();
        initialLevels.forEach(Logger::setLevel);
    }

    @Test
    void theConfigurationOfTheApplicationIsLoadedAndOnlyWritesToTheConsole() {
        // Only logback-spring.xml registers the filter.
        assertThat(context.getTurboFilterList()).hasAtLeastOneElementOfType(FrameworkLogLevelFloorFilter.class);

        List<Appender<ILoggingEvent>> appenders = new ArrayList<>();
        for (Logger logger : context.getLoggerList()) {
            logger.iteratorForAppenders().forEachRemaining(appenders::add);
        }
        appenders.remove(appender);
        assertThat(appenders).singleElement().isInstanceOf(ConsoleAppender.class);
        assertThat(root.getLevel()).isEqualTo(Level.INFO);
        assertThat(context.getLogger("org.apache").getLevel()).isEqualTo(Level.INFO);
    }

    @Test
    void theBoundSqlValuesAreNotLoggedEvenWhenTheirOwnLoggerIsSetToTrace() {
        overrideLevel(BIND);
        Logger bind = context.getLogger(BIND);

        assertThat(clinics.findBySlug("zephira-quintelon")).isEmpty();
        bind.trace("binding parameter (1:VARCHAR) <- [{}]", "zephira-quintelon");
        bind.debug("binding parameter (1:VARCHAR) <- [{}]", "zephira-quintelon");

        // The override was applied: only the filter stands in the way.
        assertThat(bind.getEffectiveLevel()).isEqualTo(Level.TRACE);
        assertThat(bind.isTraceEnabled()).isFalse();
        assertThat(bind.isDebugEnabled()).isFalse();
        assertThat(levelsLoggedBy(BIND)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"org.hibernate", BIND, "org.springframework", "org.springframework.jdbc.core.StatementCreatorUtils",
            "_org.springframework", "_org.springframework.web.servlet.HandlerMapping.Mappings", "org.apache",
            "org.apache.coyote.http11.Http11InputBuffer"})
    void aFrameworkStillLogsFromInfoUpwards(String name) {
        assertThat(levelsLoggedAtEveryLevelBy(name)).containsExactly(Level.INFO, Level.WARN, Level.ERROR);
    }

    /** The last ones only share the beginning of their name with a framework. */
    @ParameterizedTest
    @ValueSource(strings = {"com.creneaulibre", "com.creneaulibre.backend.Probe", "org.hibernatefoo", "org.apachefoo.Probe"})
    void anyOtherLoggerFollowsItsConfiguredLevel(String name) {
        assertThat(levelsLoggedAtEveryLevelBy(name))
                .containsExactly(Level.TRACE, Level.DEBUG, Level.INFO, Level.WARN, Level.ERROR);
    }

    private List<Level> levelsLoggedAtEveryLevelBy(String name) {
        overrideLevel(name);
        Logger logger = context.getLogger(name);
        logger.trace("probe");
        logger.debug("probe");
        logger.info("probe");
        logger.warn("probe");
        logger.error("probe");
        return levelsLoggedBy(name);
    }

    /** To TRACE, as logging.level.[name]=TRACE does. */
    private void overrideLevel(String name) {
        Logger logger = context.getLogger(name);
        initialLevels.putIfAbsent(logger, logger.getLevel());
        logging.setLogLevel(name, LogLevel.TRACE);
    }

    private List<Level> levelsLoggedBy(String name) {
        return List.copyOf(appender.list).stream()
                .filter(event -> event.getLoggerName().equals(name)).map(ILoggingEvent::getLevel).toList();
    }
}
