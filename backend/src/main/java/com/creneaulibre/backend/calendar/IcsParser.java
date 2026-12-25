package com.creneaulibre.backend.calendar;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the events of an RFC 5545 calendar, as far as appointments are concerned.
 *
 * <p>Events that cannot be an appointment are left out without failing the others: all-day events, missing or invalid
 * dates, unknown TZID, end not after the start, STATUS:CANCELLED. Recurrence rules are not expanded: only the first
 * occurrence, given by DTSTART, is read.
 */
final class IcsParser {

    private static final String CALENDAR = "VCALENDAR";
    private static final String EVENT = "VEVENT";

    private static final Pattern FOLD = Pattern.compile("(?:\r\n|\r|\n)[ \t]");
    private static final Pattern LINE_BREAK = Pattern.compile("\r\n|\r|\n");

    private static final Pattern DATE_TIME = Pattern.compile("([0-9]{8}T[0-9]{6})(Z?)");
    private static final DateTimeFormatter LOCAL =
            DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss").withResolverStyle(ResolverStyle.STRICT);

    /** Positive durations only (RFC 5545, section 3.3.6). The bounded lengths exclude any overflow. */
    private static final Pattern DURATION = Pattern.compile("\\+?P(?:([0-9]{1,4})W|(?:([0-9]{1,5})D)?"
            + "(?:T(?:([0-9]{1,6})H)?(?:([0-9]{1,8})M)?(?:([0-9]{1,9})S)?)?)");

    /** End of what a DATETIME column can store, with a margin; same limit as for slots created one by one. */
    private static final Instant MAX = Instant.parse("9999-01-01T00:00:00Z");

    /** @param zone TZID parameter, or null */
    private record Property(String zone, String value) {
    }

    private IcsParser() {
    }

    /**
     * @param clinicZone timezone of the times without "Z" nor TZID
     * @return the usable events, in the order of the file; empty if the content is not a complete calendar
     */
    static Optional<List<IcsEvent>> parse(String content, ZoneId clinicZone) {
        String unfolded = FOLD.matcher(content.startsWith("\uFEFF") ? content.substring(1) : content).replaceAll("");
        List<IcsEvent> events = new ArrayList<>();
        boolean complete = false;
        // Open components, innermost first. Properties of an event are only read when it is the innermost one: its
        // alarms have a DURATION too.
        Deque<String> open = new ArrayDeque<>();
        Map<String, Property> event = new HashMap<>();
        for (String line : LINE_BREAK.split(unfolded)) {
            int colon = indexOutsideQuotes(line, ':', 0);
            if (colon < 0) {
                continue;
            }
            int nameEnd = indexOutsideQuotes(line, ';', 0);
            nameEnd = nameEnd < 0 || nameEnd > colon ? colon : nameEnd;
            String name = line.substring(0, nameEnd).strip().toUpperCase(Locale.ROOT);
            String value = line.substring(colon + 1);
            switch (name) {
                case "BEGIN" -> {
                    String component = value.strip().toUpperCase(Locale.ROOT);
                    if (component.equals(CALENDAR)) {
                        open.clear();
                    } else if (open.isEmpty()) {
                        // Outside of any calendar.
                        continue;
                    } else if (component.equals(EVENT)) {
                        // Events are never nested: a previous one still open is truncated, and dropped.
                        while (!open.peek().equals(CALENDAR)) {
                            open.pop();
                        }
                        event.clear();
                    }
                    open.push(component);
                }
                case "END" -> {
                    String component = value.strip().toUpperCase(Locale.ROOT);
                    if (component.equals(EVENT) && component.equals(open.peek())) {
                        toEvent(event, clinicZone).ifPresent(events::add);
                    }
                    if (open.contains(component)) {
                        while (!open.pop().equals(component)) {
                            // Also closes the unfinished components inside this one.
                        }
                        complete |= component.equals(CALENDAR);
                    }
                }
                default -> {
                    if (EVENT.equals(open.peek())) {
                        event.putIfAbsent(name, new Property(timeZoneId(line.substring(nameEnd, colon)), value));
                    }
                }
            }
        }
        return complete ? Optional.of(events) : Optional.empty();
    }

    private static Optional<IcsEvent> toEvent(Map<String, Property> event, ZoneId clinicZone) {
        Property status = event.get("STATUS");
        if (status != null && status.value().strip().equalsIgnoreCase("CANCELLED")) {
            return Optional.empty();
        }
        Instant start = instant(event.get("DTSTART"), clinicZone);
        if (start == null) {
            return Optional.empty();
        }
        Instant end = event.containsKey("DTEND")
                ? instant(event.get("DTEND"), clinicZone)
                : plus(start, event.get("DURATION"));
        if (end == null || !end.isAfter(start) || !end.isBefore(MAX)) {
            return Optional.empty();
        }
        Property summary = event.get("SUMMARY");
        return Optional.of(new IcsEvent(start, end, summary == null ? null : unescape(summary.value())));
    }

    /**
     * Local times skipped or repeated by a change to or from daylight saving time are resolved as RFC 5545 requires
     * (section 3.3.5), which is also what java.time does: offset before the gap, first of the two occurrences.
     *
     * @return null if the property is missing, invalid or a date without time
     */
    private static Instant instant(Property property, ZoneId clinicZone) {
        if (property == null) {
            return null;
        }
        Matcher matcher = DATE_TIME.matcher(property.value().strip());
        if (!matcher.matches()) {
            return null;
        }
        try {
            ZoneId zone;
            if (!matcher.group(2).isEmpty()) {
                zone = ZoneOffset.UTC;
            } else {
                zone = property.zone() == null ? clinicZone : ZoneId.of(property.zone());
            }
            return LocalDateTime.parse(matcher.group(1), LOCAL).atZone(zone).toInstant();
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** @return null if the duration is missing or invalid */
    private static Instant plus(Instant start, Property duration) {
        Matcher matcher = duration == null ? null : DURATION.matcher(duration.value().strip());
        if (matcher == null || !matcher.matches()) {
            return null;
        }
        return start.plus(Duration.ofDays(7 * number(matcher, 1) + number(matcher, 2))
                .plusHours(number(matcher, 3))
                .plusMinutes(number(matcher, 4))
                .plusSeconds(number(matcher, 5)));
    }

    private static long number(Matcher matcher, int group) {
        return matcher.group(group) == null ? 0 : Long.parseLong(matcher.group(group));
    }

    /** @param parameters such as {@code ;VALUE=DATE-TIME;TZID="America/Toronto"} */
    private static String timeZoneId(String parameters) {
        int start = 0;
        while (start < parameters.length()) {
            int next = indexOutsideQuotes(parameters, ';', start + 1);
            int end = next < 0 ? parameters.length() : next;
            String parameter = parameters.substring(start + 1, end).strip();
            if (parameter.regionMatches(true, 0, "TZID=", 0, 5)) {
                return parameter.substring(5).replace("\"", "").strip();
            }
            start = end;
        }
        return null;
    }

    private static int indexOutsideQuotes(String text, char searched, int from) {
        boolean quoted = false;
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (c == searched && !quoted) {
                return i;
            }
        }
        return -1;
    }

    /** Reverse of {@link IcsWriter#escape}. */
    private static String unescape(String text) {
        StringBuilder result = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                char escaped = text.charAt(++i);
                result.append(escaped == 'n' || escaped == 'N' ? '\n' : escaped);
            } else {
                result.append(c);
            }
        }
        return result.toString();
    }
}
