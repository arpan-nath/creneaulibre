package com.creneaulibre.backend.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import java.util.List;
import org.slf4j.Marker;

/**
 * Denies the DEBUG and TRACE events of the frameworks, which contain patient data (bound SQL values, entities, request
 * bodies and URLs). Registered in logback-spring.xml.
 *
 * <p>Logback calls it before it compares the levels: unlike the level of a parent logger, it cannot be bypassed by a
 * more specific one, such as LOGGING_LEVEL_ORG_HIBERNATE_ORM_JDBC_BIND=TRACE. Loggers outside these packages, and events
 * at INFO and above, are left to the configured levels.
 */
public class FrameworkLogLevelFloorFilter extends TurboFilter {

    /** The underscore is the prefix of the loggers that Spring uses for the details of HTTP requests. */
    private static final List<String> PACKAGES =
            List.of("org.hibernate", "org.springframework", "_org.springframework", "org.apache");

    @Override
    public FilterReply decide(Marker marker, Logger logger, Level level, String format, Object[] params, Throwable t) {
        return level.toInt() < Level.INFO_INT && isFramework(logger.getName()) ? FilterReply.DENY : FilterReply.NEUTRAL;
    }

    private static boolean isFramework(String logger) {
        for (String name : PACKAGES) {
            if (logger.startsWith(name) && (logger.length() == name.length() || logger.charAt(name.length()) == '.')) {
                return true;
            }
        }
        return false;
    }
}
