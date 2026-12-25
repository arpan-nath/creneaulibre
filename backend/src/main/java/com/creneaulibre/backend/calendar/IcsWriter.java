package com.creneaulibre.backend.calendar;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.Slot;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Writes the slots of a clinic as an RFC 5545 calendar. */
final class IcsWriter {

    private static final DateTimeFormatter UTC =
            DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    /** Maximum length of a line, in bytes and without its line break (RFC 5545, section 3.1). */
    private static final int MAX_LINE_BYTES = 75;

    private final StringBuilder out = new StringBuilder();

    private IcsWriter() {
    }

    /** Patients are deliberately left out: the feed is copied to third-party calendars. */
    static String write(Clinic clinic, List<Slot> slots, Instant now) {
        IcsWriter ics = new IcsWriter();
        ics.line("BEGIN:VCALENDAR");
        ics.line("VERSION:2.0");
        ics.line("PRODID:-//CreneauLibre//Calendar//EN");
        ics.line("CALSCALE:GREGORIAN");
        ics.line("METHOD:PUBLISH");
        ics.line("X-WR-CALNAME:" + escape(clinic.getName()));
        ics.line("X-WR-TIMEZONE:" + clinic.getTimezone());
        for (Slot slot : slots) {
            ics.event(slot, now);
        }
        ics.line("END:VCALENDAR");
        return ics.out.toString();
    }

    private void event(Slot slot, Instant now) {
        String service = slot.getService().getName();
        line("BEGIN:VEVENT");
        line("UID:slot-" + slot.getId() + "@creneaulibre");
        line("DTSTAMP:" + UTC.format(now));
        line("DTSTART:" + UTC.format(slot.getStartsAt()));
        line("DTEND:" + UTC.format(slot.getEndsAt()));
        line("SUMMARY:" + escape(service + " - " + slot.getPractitionerName() + " (" + slot.getStatus() + ")"));
        line("DESCRIPTION:" + escape("Service : " + service
                + "\nPraticien : " + slot.getPractitionerName()
                + "\nStatut : " + slot.getStatus()));
        line("END:VEVENT");
    }

    /** Escapes a TEXT value (RFC 5545, section 3.3.11); control characters other than tabs are not allowed there. */
    static String escape(String text) {
        return text.replace("\\", "\\\\")
                .replace(";", "\\;")
                .replace(",", "\\,")
                .replaceAll("\r\n|\r|\n", "\\\\n")
                .replaceAll("[\\p{Cntrl}&&[^\t]]", "");
    }

    /** Folds long lines: each continuation starts with a space, and no character is cut in the middle of its bytes. */
    private void line(String content) {
        int length = 0;
        for (int i = 0; i < content.length(); ) {
            int character = content.codePointAt(i);
            int bytes = character < 0x80 ? 1 : character < 0x800 ? 2 : character < 0x10000 ? 3 : 4;
            if (length + bytes > MAX_LINE_BYTES) {
                out.append("\r\n ");
                length = 1;
            }
            out.appendCodePoint(character);
            length += bytes;
            i += Character.charCount(character);
        }
        out.append("\r\n");
    }
}
