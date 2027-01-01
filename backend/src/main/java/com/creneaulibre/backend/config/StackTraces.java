package com.creneaulibre.backend.config;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** What may be logged of an unexpected exception. */
public final class StackTraces {

    private StackTraces() {
    }

    /**
     * Types and stack frames of the exception, of all its causes and of all the suppressed exceptions, without their
     * messages: the message of a database driver or of a framework can quote the refused value, such as the phone, the
     * email or the token of a patient.
     */
    public static String withoutMessages(Throwable error) {
        StringBuilder text = new StringBuilder();
        append(text, error, "", "", Collections.newSetFromMap(new IdentityHashMap<>()));
        return text.toString();
    }

    /** Laid out like Throwable#printStackTrace. */
    private static void append(StringBuilder text, Throwable error, String label, String indent, Set<Throwable> seen) {
        String prefix = label;
        for (Throwable current = error; current != null; current = current.getCause()) {
            text.append('\n').append(indent).append(prefix).append(current.getClass().getName());
            if (!seen.add(current)) {
                text.append(" (already logged above)");
                return;
            }
            for (StackTraceElement frame : current.getStackTrace()) {
                text.append('\n').append(indent).append("\tat ").append(frame);
            }
            for (Throwable suppressed : current.getSuppressed()) {
                append(text, suppressed, "Suppressed: ", indent + "\t", seen);
            }
            prefix = "Caused by: ";
        }
    }
}
