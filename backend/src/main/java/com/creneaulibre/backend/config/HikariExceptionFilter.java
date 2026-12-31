package com.creneaulibre.backend.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import org.slf4j.Marker;
import org.slf4j.helpers.MessageFormatter;

/**
 * Removes the messages of the exceptions that HikariCP logs, such as the SQLException of the query that was running when
 * a connection broke (WARN): they can quote patient data. Registered in logback-spring.xml.
 *
 * <p>The event is replaced with the same one, at the same level, where {@link StackTraces#withoutMessages} stands for the
 * exception. The events without any exception are left as they are, including the few in which HikariCP quotes the
 * message of an exception as a mere text, when it opens or validates a connection.
 */
public class HikariExceptionFilter extends TurboFilter {

    private static final String PACKAGE = "com.zaxxer.hikari.";

    @Override
    public FilterReply decide(Marker marker, Logger logger, Level level, String format, Object[] params, Throwable t) {
        if (!logger.getName().startsWith(PACKAGE)) {
            return FilterReply.NEUTRAL;
        }
        Object[] values = params == null ? new Object[0] : params.clone();
        Throwable error = t;
        for (int i = 0; i < values.length; i++) {
            if (values[i] instanceof Throwable value) {
                // HikariCP gives the exception as the last argument, rather than apart.
                error = value;
                values[i] = value.getClass().getName();
            }
        }
        if (error == null) {
            return FilterReply.NEUTRAL;
        }
        if (logger.isEnabledFor(marker, level)) {
            String message = MessageFormatter.arrayFormat(format, values).getMessage();
            // Comes back to this filter, without any exception this time.
            logger.log(marker, Logger.FQCN, Level.toLocationAwareLoggerInteger(level), "{}{}",
                    new Object[] {message, StackTraces.withoutMessages(error)}, null);
        }
        return FilterReply.DENY;
    }
}
