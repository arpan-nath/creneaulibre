package com.creneaulibre.backend.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import java.util.Set;
import org.slf4j.Marker;
import org.slf4j.helpers.MessageFormatter;

/**
 * Removes the messages of the exceptions that these loggers log themselves, since they can quote patient data.
 * Registered in logback-spring.xml.
 *
 * <ul>
 * <li>HikariCP: the SQLException of the query that was running when a connection broke (WARN).
 * <li>The transaction callbacks of Spring: an Error of a listener called after the commit, such as
 * OfferNotificationListener. Spring stops it there, and its message quotes the whole event: contact details and links.
 * <li>The transactions of Spring, from TransactionTemplate (consent gate, opt-outs) or @Transactional: the exception that
 * caused a rollback, when the rollback fails as well (ERROR).
 * </ul>
 *
 * <p>The event is replaced with the same one, at the same level, where {@link StackTraces#withoutMessages} stands for the
 * exception. The events without any exception are left as they are, including the few in which HikariCP quotes the
 * message of an exception as a mere text, when it opens or validates a connection.
 */
public class FrameworkExceptionFilter extends TurboFilter {

    private static final String HIKARI = "com.zaxxer.hikari.";
    private static final Set<String> TRANSACTIONS = Set.of(
            "org.springframework.transaction.support.TransactionSynchronizationUtils",
            "org.springframework.transaction.support.TransactionTemplate",
            "org.springframework.transaction.interceptor.TransactionInterceptor");

    @Override
    public FilterReply decide(Marker marker, Logger logger, Level level, String format, Object[] params, Throwable t) {
        if (!logger.getName().startsWith(HIKARI) && !TRANSACTIONS.contains(logger.getName())) {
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
