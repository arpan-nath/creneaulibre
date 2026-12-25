package com.creneaulibre.backend.web;

import com.creneaulibre.backend.calendar.CalendarService;
import java.nio.charset.StandardCharsets;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Unauthenticated: calendar applications subscribe to this URL, whose token is the secret. */
@RestController
public class PublicCalendarController {

    private static final MediaType TEXT_CALENDAR = new MediaType("text", "calendar", StandardCharsets.UTF_8);

    private final CalendarService calendar;

    public PublicCalendarController(CalendarService calendar) {
        this.calendar = calendar;
    }

    /** The mapping declares no media type, so that no Accept header can turn the feed or its 404 into a 406. */
    @GetMapping("/api/public/calendar/{token}.ics")
    public ResponseEntity<byte[]> feed(@PathVariable String token) {
        return ResponseEntity.ok()
                .contentType(TEXT_CALENDAR)
                .cacheControl(CacheControl.noStore())
                // Otherwise Spring, which does not know this extension, names the file f.txt.
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"creneaulibre.ics\"")
                .body(calendar.feed(token).getBytes(StandardCharsets.UTF_8));
    }
}
