package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

/** Import of appointments from an .ics file (contract v1.5, section 11). The clock is at 2027-01-15T12:00:00Z. */
class CalendarImportApiTest extends ApiTestSupport {

    private static final int MAX_BYTES = 262_144;

    @Autowired
    private JdbcTemplate jdbc;

    private Session owner;

    @BeforeEach
    void registerClinic() throws Exception {
        owner = register("Clinique Rosemont", "admin@rosemont.ca");
    }

    @Test
    void createsBookedSlots() throws Exception {
        importIcs("Dr. Tremblay", calendar(event("DTSTART:20270116T140000Z", "DTEND:20270116T143000Z")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$.importedCount").value(1))
                .andExpect(jsonPath("$.skippedDuplicates").value(0))
                .andExpect(jsonPath("$.skippedPast").value(0))
                .andExpect(jsonPath("$.slots.length()").value(1))
                .andExpect(jsonPath("$.slots[0].id").isNumber())
                .andExpect(jsonPath("$.slots[0].clinicId").value(owner.clinicId()))
                .andExpect(jsonPath("$.slots[0].serviceId").value(owner.serviceId()))
                .andExpect(jsonPath("$.slots[0].practitionerName").value("Dr. Tremblay"))
                .andExpect(jsonPath("$.slots[0].startsAt").value("2027-01-16T14:00:00Z"))
                .andExpect(jsonPath("$.slots[0].endsAt").value("2027-01-16T14:30:00Z"))
                .andExpect(jsonPath("$.slots[0].status").value("BOOKED"));
        getAs(owner.token(), owner.path("/slots")).andExpect(jsonPath("$.length()").value(1));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "DTSTART:20270116T140000Z                             | DTEND:20270116T143000Z | 2027-01-16T14:00:00Z | 2027-01-16T14:30:00Z",
            // Winter, then summer time.
            "DTSTART;TZID=America/Toronto:20270120T093000         | DTEND;TZID=America/Toronto:20270120T100000 | 2027-01-20T14:30:00Z | 2027-01-20T15:00:00Z",
            "DTSTART;TZID=America/Toronto:20270715T093000         | DTEND;TZID=America/Toronto:20270715T100000 | 2027-07-15T13:30:00Z | 2027-07-15T14:00:00Z",
            // 02:30 does not exist on 2027-03-14; 01:30 happens twice on 2027-11-07. RFC 5545, section 3.3.5.
            "DTSTART;TZID=America/Toronto:20270314T023000         | DURATION:PT30M         | 2027-03-14T07:30:00Z | 2027-03-14T08:00:00Z",
            "DTSTART;TZID=America/Toronto:20271107T013000         | DURATION:PT30M         | 2027-11-07T05:30:00Z | 2027-11-07T06:00:00Z",
            "DTSTART;VALUE=DATE-TIME;TZID=\"Europe/Paris\":20270120T093000 | DTEND:20270120T090000Z | 2027-01-20T08:30:00Z | 2027-01-20T09:00:00Z",
            "dtstart;tzid=Asia/Tokyo:20270120T093000              | duration:PT1H30M       | 2027-01-20T00:30:00Z | 2027-01-20T02:00:00Z",
            // Floating time, in the timezone of the clinic.
            "DTSTART:20270120T093000                              | DTEND:20270120T100000  | 2027-01-20T14:30:00Z | 2027-01-20T15:00:00Z",
            "DTSTART:20270715T093000                              | DURATION:P1DT1H        | 2027-07-15T13:30:00Z | 2027-07-16T14:30:00Z",
            "DTSTART:20270116T140000Z                             | DURATION:P1W           | 2027-01-16T14:00:00Z | 2027-01-23T14:00:00Z"})
    void convertsTimesToUtc(String start, String end, String startsAt, String endsAt) throws Exception {
        importIcs("Dr. Roy", calendar(event(start, end)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importedCount").value(1))
                .andExpect(jsonPath("$.slots[0].startsAt").value(startsAt))
                .andExpect(jsonPath("$.slots[0].endsAt").value(endsAt));
    }

    @Test
    void floatingTimesFollowTheTimezoneOfTheClinic() throws Exception {
        jdbc.update("UPDATE clinics SET timezone = 'Asia/Tokyo'");

        importIcs("Dr. Roy", calendar(event("DTSTART:20270120T093000", "DTEND:20270120T100000")))
                .andExpect(jsonPath("$.slots[0].startsAt").value("2027-01-20T00:30:00Z"));
    }

    @Test
    void unfoldsLinesAndIgnoresNestedComponents() throws Exception {
        String ics = "\uFEFFBEGIN:VCALENDAR\r\nBEGIN:VTIMEZONE\r\nTZID:X\r\nBEGIN:STANDARD\r\nDTSTART:19701101T020000\r\n"
                + "END:STANDARD\r\nEND:VTIMEZONE\r\nBEGIN:VEVENT\r\nDTSTART;TZID=America/Tor\r\n onto:20270120T0930\r\n\t00\r\n"
                + "BEGIN:VALARM\r\nDURATION:PT5M\r\nDTEND:20300101T000000Z\r\nSUMMARY:Alarme\r\nEND:VALARM\r\n"
                + "DURATION:PT30M\r\nSUMMARY:Dr. Trem\r\n blay\\, orthodontiste\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n";

        for (String content : new String[] {ics, ics.replace("\r\n", "\n").replace("20270120", "20270121")}) {
            importIcs(null, content)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.importedCount").value(1))
                    .andExpect(jsonPath("$.slots[0].practitionerName").value("Dr. Tremblay, orthodontiste"));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM slots WHERE ends_at = '2027-01-20 15:00:00'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void theSummaryIsTheFallbackPractitionerName() throws Exception {
        String times = "DTSTART:20270116T140000Z\r\nDTEND:20270116T143000Z";
        String ics = calendar(event(times, "SUMMARY:  Dr. A\\; B\\nC\\\\n  "), event(times, "SUMMARY:" + "é".repeat(200)),
                event(times, "SUMMARY:" + "x".repeat(149) + "😀"), event(times, "SUMMARY:   "), event(times));

        JsonNode result = read(importIcs("  ", ics).andExpect(status().isOk()));

        // The last two events have no usable name.
        assertThat(result.get("slots")).extracting(slot -> slot.get("practitionerName").asText())
                .containsExactly("Dr. A; B C\\n", "é".repeat(150), "x".repeat(149));
        importIcs("Dr. Roy", calendar(event(times, "SUMMARY:Marie Gagnon")))
                .andExpect(jsonPath("$.slots[0].practitionerName").value("Dr. Roy"));
    }

    @Test
    void skipsPastEvents() throws Exception {
        importIcs("Dr. Roy", calendar(
                event("DTSTART:20270115T113000Z", "DTEND:20270115T123000Z"),
                event("DTSTART:20270115T120000Z", "DTEND:20270115T123000Z"),
                event("DTSTART:20270115T120001Z", "DTEND:20270115T123000Z")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importedCount").value(1))
                .andExpect(jsonPath("$.skippedPast").value(2))
                .andExpect(jsonPath("$.skippedDuplicates").value(0));
    }

    @Test
    void skipsExactDuplicatesOfTheFileAndOfTheDatabase() throws Exception {
        String first = event("DTSTART:20270116T140000Z", "DTEND:20270116T143000Z");
        // Same instants, written in another timezone.
        String same = event("DTSTART;TZID=America/Toronto:20270116T090000", "DURATION:PT30M");
        String longer = event("DTSTART:20270116T140000Z", "DTEND:20270116T150000Z");

        importIcs("Dr. Roy", calendar(first, same, longer))
                .andExpect(jsonPath("$.importedCount").value(2))
                .andExpect(jsonPath("$.skippedDuplicates").value(1));
        // A freed slot must not come back as BOOKED.
        jdbc.update("UPDATE slots SET status = 'OPEN'");
        importIcs("Dr. Roy", calendar(first, same, longer))
                .andExpect(jsonPath("$.importedCount").value(0))
                .andExpect(jsonPath("$.skippedDuplicates").value(3))
                .andExpect(jsonPath("$.slots").isEmpty());
        importIcs("Dr. Tremblay", calendar(first)).andExpect(jsonPath("$.importedCount").value(1));
        long otherService = createdId(postAs(owner.token(), owner.path("/services"),
                "{\"name\": \"Suivi\", \"durationMinutes\": 20}"));
        importIcs(otherService, "Dr. Roy", calendar(first)).andExpect(jsonPath("$.importedCount").value(1));
    }

    @Test
    void ignoresUnusableEvents() throws Exception {
        importIcs("Dr. Roy", calendar(
                event("DTSTART;VALUE=DATE:20270116", "DTEND;VALUE=DATE:20270117"),
                event("DTSTART:20270116", "DTEND:20270117"),
                event("DTSTART:20270116T140000Z", "DTEND:20270116T140000Z"),
                event("DTSTART:20270116T140000Z", "DTEND:20270116T130000Z"),
                event("DTSTART:20270116T140000Z", "DURATION:-PT30M"),
                event("DTSTART:20270116T140000Z", "DURATION:bientôt"),
                event("DTSTART:20270116T140000Z"),
                event("DTEND:20270116T140000Z"),
                event("DTSTART:20270230T140000Z", "DTEND:20270230T143000Z"),
                event("DTSTART;TZID=Nulle/Part:20270116T140000", "DURATION:PT30M"),
                event("DTSTART:99991231T140000Z", "DURATION:P9W"),
                event("DTSTART:20270116T140000Z", "DTEND:20270116T143000Z", "STATUS:CANCELLED"),
                "BEGIN:VEVENT\r\nDTSTART:20270116T140000Z\r\nDTEND:20270116T143000Z\r\n"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importedCount").value(0))
                .andExpect(jsonPath("$.skippedPast").value(0))
                .andExpect(jsonPath("$.skippedDuplicates").value(0));
        importIcs("Dr. Roy", calendar()).andExpect(status().isOk()).andExpect(jsonPath("$.importedCount").value(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  \r\n ", "bonjour", "BEGIN:VCALENDAR\r\nVERSION:2.0", "END:VCALENDAR",
            "END:VCALENDAR\r\nBEGIN:VCALENDAR", "SUMMARY:BEGIN:VCALENDAR END:VCALENDAR"})
    void refusesWhatIsNotACalendar(String content) throws Exception {
        importIcs("Dr. Roy", content).andExpect(error(400, "VALIDATION_ERROR"));
    }

    @Test
    void limitsTheContentTo256KbOfUtf8() throws Exception {
        String empty = calendar("X-NOTE:\r\n");
        // Two bytes per character: a limit in characters would accept twice as much.
        String padding = "é".repeat((MAX_BYTES - empty.length()) / 2) + "x".repeat((MAX_BYTES - empty.length()) % 2);

        importIcs("Dr. Roy", calendar("X-NOTE:" + padding + "\r\n")).andExpect(status().isOk());
        importIcs("Dr. Roy", calendar("X-NOTE:" + padding + "x\r\n")).andExpect(error(400, "VALIDATION_ERROR"));
    }

    @Test
    void validatesTheOtherFields() throws Exception {
        String ics = calendar(event("DTSTART:20270116T140000Z", "DTEND:20270116T143000Z"));

        importIcs((Long) null, "Dr. Roy", ics).andExpect(error(400, "VALIDATION_ERROR"));
        importIcs("x".repeat(151), ics).andExpect(error(400, "VALIDATION_ERROR"));
        importIcs("Dr. Roy", null).andExpect(error(400, "VALIDATION_ERROR"));
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        importIcs(other.serviceId(), "Dr. Roy", ics).andExpect(error(404, "NOT_FOUND"));
        importIcs(999_999L, "Dr. Roy", ics).andExpect(error(404, "NOT_FOUND"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM slots", Integer.class)).isZero();
    }

    private static String event(String... lines) {
        return "BEGIN:VEVENT\r\nUID:x\r\n" + String.join("\r\n", lines) + "\r\nEND:VEVENT\r\n";
    }

    private static String calendar(String... components) {
        return "BEGIN:VCALENDAR\r\nVERSION:2.0\r\n" + String.join("", components) + "END:VCALENDAR\r\n";
    }

    private ResultActions importIcs(String practitionerName, String icsContent) throws Exception {
        return importIcs(owner.serviceId(), practitionerName, icsContent);
    }

    private ResultActions importIcs(Long serviceId, String practitionerName, String icsContent) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("serviceId", serviceId);
        body.put("practitionerName", practitionerName);
        body.put("icsContent", icsContent);
        return postAs(owner.token(), owner.path("/calendar/import-ics"), json.writeValueAsString(body));
    }
}
