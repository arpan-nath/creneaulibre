package com.creneaulibre.backend.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import java.sql.SQLException;
import java.util.regex.Pattern;
import org.slf4j.Marker;

/**
 * Removes the messages of the database from the logs of Hibernate's SqlExceptionHelper: they can quote the refused value,
 * such as the email of a patient ("Duplicate entry '...'"). Registered in logback-spring.xml.
 *
 * <p>For each SQLException, Hibernate logs its code and SQLState (WARN), then its message alone (ERROR). Only the first
 * is let through, as an allow-list: anything else from this logger is denied. The message is replaced with an ERROR event
 * that gives the code, the SQLState and the type of the exception.
 *
 * <p>The type is only known from the DEBUG event that Hibernate logs first, with the exception. This filter therefore
 * reports DEBUG as enabled for this logger, whatever its level, and denies the event itself. For that reason, it must be
 * registered before {@link FrameworkLogLevelFloorFilter}, which would answer that DEBUG is disabled.
 *
 * <p>Logback calls it before it compares the levels: no configured level lets a message through. At level OFF, Hibernate
 * logs nothing at all.
 */
public class SqlErrorMessageFilter extends TurboFilter {

    private static final String LOGGER = "org.hibernate.engine.jdbc.spi.SqlExceptionHelper";

    private static final String REPORT = "SQL Error: {}, SQLState: {}, type: {}";

    /**
     * The DEBUG event of an SQLWarning, which is not an error: its code is enough. Its type would not tell them apart, as
     * the exception of MySQL for a value too long is a DataTruncation, and therefore an SQLWarning.
     */
    private static final String WARNING = "SQL Warning";

    /** What Hibernate logs of an SQLException or of an SQLWarning, besides its message. */
    private static final Pattern CODES =
            Pattern.compile("SQL (Error|Warning Code): -?\\d+, SQLState: (null|[0-9A-Za-z]{5})");

    private static final Pattern SQL_STATE = Pattern.compile("[0-9A-Za-z]{5}");

    @Override
    public FilterReply decide(Marker marker, Logger logger, Level level, String format, Object[] params, Throwable t) {
        if (!LOGGER.equals(logger.getName())) {
            return FilterReply.NEUTRAL;
        }
        if (format == null) {
            // isDebugEnabled() and the like: there is no event yet.
            return level == Level.DEBUG ? FilterReply.ACCEPT : FilterReply.NEUTRAL;
        }
        if (level == Level.DEBUG && t instanceof SQLException error && !WARNING.equals(format)) {
            report(logger, error);
            return FilterReply.DENY;
        }
        // The same instance: only this class can log it, with values that it has checked.
        boolean safe = format == REPORT || (t == null && CODES.matcher(format).matches());
        return safe ? FilterReply.NEUTRAL : FilterReply.DENY;
    }

    private static void report(Logger logger, SQLException first) {
        for (SQLException error = first; error != null; error = error.getNextException()) {
            logger.error(REPORT, error.getErrorCode(), state(error), error.getClass().getName());
        }
    }

    private static String state(SQLException error) {
        String state = error.getSQLState();
        return state == null || SQL_STATE.matcher(state).matches() ? state : "invalid";
    }
}
