package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;

/** NoPatientPiiInLogsGuardTest checks it with what the application really logs. */
class StackTracesTest {

    private static final String SECRET = "zephira.quintelon@example.test";

    @Test
    void keepsTheTypesOfTheCausesAndOfTheSuppressedExceptionsAtAnyDepth() {
        SQLException suppressed = new SQLException(SECRET, new IOException(SECRET, new ArithmeticException(SECRET)));
        suppressed.addSuppressed(new UnsupportedOperationException(SECRET));
        IllegalArgumentException cause = new IllegalArgumentException(SECRET);
        cause.addSuppressed(new ClassCastException(SECRET));
        IllegalStateException error = new IllegalStateException(SECRET, cause);
        error.addSuppressed(suppressed);

        String text = StackTraces.withoutMessages(error);

        assertThat(text).doesNotContain(SECRET).contains("\n\tat ", "\n\t\tat ");
        // Indented like the JDK does: each cause is at the level of the exception that it explains.
        assertThat(text.lines().filter(line -> !line.isBlank() && !line.strip().startsWith("at "))).containsExactly(
                "java.lang.IllegalStateException",
                "\tSuppressed: java.sql.SQLException",
                "\t\tSuppressed: java.lang.UnsupportedOperationException",
                "\tCaused by: java.io.IOException",
                "\tCaused by: java.lang.ArithmeticException",
                "Caused by: java.lang.IllegalArgumentException",
                "\tSuppressed: java.lang.ClassCastException");
    }

    @Test
    void stopsAtAnExceptionThatItHasAlreadyLogged() {
        IllegalStateException error = new IllegalStateException(SECRET);
        IllegalArgumentException cause = new IllegalArgumentException(SECRET, error);
        error.initCause(cause);
        error.addSuppressed(cause);

        String text = StackTraces.withoutMessages(error);

        assertThat(text).doesNotContain(SECRET);
        assertThat(text.lines().filter(line -> !line.isBlank() && !line.strip().startsWith("at "))).containsExactly(
                "java.lang.IllegalStateException",
                "\tSuppressed: java.lang.IllegalArgumentException",
                "\tCaused by: java.lang.IllegalStateException (already logged above)",
                "Caused by: java.lang.IllegalArgumentException (already logged above)");
    }
}
