package com.creneaulibre.backend.config;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** What may be logged of an unexpected exception. */
public final class StackTraces {

    private StackTraces() {
    }

    /**
     * Types and stack frames of the exception and of all its causes, without their messages: the message of a database
     * driver or of a framework can quote the refused value, such as the phone, the email or the token of a patient.
     */
    public static String withoutMessages(Throwable error) {
        StringBuilder text = new StringBuilder();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable current = error; current != null && seen.add(current); current = current.getCause()) {
            text.append('\n').append(current == error ? "" : "Caused by: ").append(current.getClass().getName());
            for (StackTraceElement frame : current.getStackTrace()) {
                text.append("\n\tat ").append(frame);
            }
            for (Throwable suppressed : current.getSuppressed()) {
                text.append("\n\tSuppressed: ").append(suppressed.getClass().getName());
                for (StackTraceElement frame : suppressed.getStackTrace()) {
                    text.append("\n\t\tat ").append(frame);
                }
            }
        }
        return text.toString();
    }
}
