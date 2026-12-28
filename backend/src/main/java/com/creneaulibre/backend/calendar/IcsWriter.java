package com.creneaulibre.backend.calendar;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Writes RFC 5545 calendars: the slots of a clinic, or the appointment of a patient. */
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
        ics.begin();
        ics.line("METHOD:PUBLISH");
        ics.line("X-WR-CALNAME:" + escape(clinic.getName()));
        ics.line("X-WR-TIMEZONE:" + clinic.getTimezone());
        for (Slot slot : slots) {
            ics.event(slot, now);
        }
        ics.line("END:VCALENDAR");
        return ics.out.toString();
    }

    /**
     * The appointment obtained through an offer, for the calendar of the patient, whose name is left out. Its UID is
     * the one of the offer: it must not replace the event of the clinic feed in a calendar that has both.
     */
    static String writeAppointment(SlotOffer offer, Instant now) {
        Slot slot = offer.getSlot();
        String service = slot.getService().getName();
        String clinic = slot.getClinic().getName();
        String practitioner = slot.getPractitionerName();
        String description = "Service : " + service + "\nClinique : " + clinic;
        if (practitioner != null && !practitioner.isBlank()) {
            description += "\nPraticien : " + practitioner;
        }
        IcsWriter ics = new IcsWriter();
        ics.begin();
        ics.line("BEGIN:VEVENT");
        ics.line("UID:offer-" + offer.getId() + "@creneaulibre");
        ics.period(slot, now);
        ics.line("SUMMARY:" + escape(service + " — " + clinic));
        ics.line("DESCRIPTION:" + escape(description));
        ics.location(slot.getClinic().getAddress());
        ics.line("END:VEVENT");
        ics.line("END:VCALENDAR");
        return ics.out.toString();
    }

    private void begin() {
        line("BEGIN:VCALENDAR");
        line("VERSION:2.0");
        line("PRODID:-//CreneauLibre//Calendar//EN");
        line("CALSCALE:GREGORIAN");
    }

    private void period(Slot slot, Instant now) {
        line("DTSTAMP:" + UTC.format(now));
        line("DTSTART:" + UTC.format(slot.getStartsAt()));
        line("DTEND:" + UTC.format(slot.getEndsAt()));
    }

    /** Nothing at all without an address, including one of which nothing is left once escaped. */
    private void location(String address) {
        if (address == null || address.isBlank()) {
            return;
        }
        String location = escape(address);
        if (!location.isBlank()) {
            line("LOCATION:" + location);
        }
    }

    private void event(Slot slot, Instant now) {
        String service = slot.getService().getName();
        line("BEGIN:VEVENT");
        line("UID:slot-" + slot.getId() + "@creneaulibre");
        period(slot, now);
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
