package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.SlotStatus;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;

/** Subscribable calendar (contract v1.5, section 11). */
class CalendarFeedApiTest extends ApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void describesTheFeed() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        String token = jdbc.queryForObject("SELECT calendar_feed_token FROM clinics", String.class);

        getAs(owner.token(), owner.path("/calendar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$.feedUrl").value("http://localhost:8080/api/public/calendar/" + token + ".ics"))
                .andExpect(jsonPath("$.token").value(token))
                .andExpect(jsonPath("$.timezone").value("America/Toronto"));
    }

    @Test
    void generatesTheTokenOfAnOlderClinicOnce() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        jdbc.update("UPDATE clinics SET calendar_feed_token = NULL");

        String token = feedToken(owner);

        assertThat(token).matches("[0-9a-f]{64}");
        assertThat(feedToken(owner)).isEqualTo(token);
        feed(token);
    }

    @Test
    void rotatingInvalidatesTheOldFeedImmediately() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        String old = feedToken(owner);
        feed(old);

        JsonNode rotated = read(postAs(owner.token(), owner.path("/calendar/rotate-token"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$.timezone").value("America/Toronto")));
        String token = rotated.get("token").asText();

        assertThat(token).matches("[0-9a-f]{64}").isNotEqualTo(old);
        assertThat(rotated.get("feedUrl").asText()).endsWith("/api/public/calendar/" + token + ".ics");
        getAs(null, "/api/public/calendar/" + old + ".ics").andExpect(error(404, "NOT_FOUND"));
        feed(token);
        assertThat(feedToken(owner)).isEqualTo(token);
    }

    @Test
    void anUnknownFeedIsAJsonErrorWhateverTheClientAccepts() throws Exception {
        String path = "/api/public/calendar/" + TestData.newToken() + ".ics";
        getAs(null, path).andExpect(error(404, "NOT_FOUND"));
        mockMvc.perform(get(path).accept("text/calendar")).andExpect(error(404, "NOT_FOUND"));
    }

    @Test
    void exportsTheSlotsAsRfc5545() throws Exception {
        Session owner = register("Clinique A, B; C\\\\D", "admin@rosemont.ca");
        long later = createSlot(owner, "Dr. Roy", "2027-01-16T14:30:00Z", "2027-01-16T15:00:00Z");
        long first = createSlot(owner, "Dre. Côté, MD; \\\\ chef\\nBureau 2", "2027-07-15T14:30:00Z",
                "2027-07-15T15:00:00Z");
        jdbc.update("UPDATE slots SET starts_at = '2027-01-15 09:00:00' WHERE id = ?", first);
        long open = data.slotOf(owner.clinicId(), owner.serviceId(), SlotStatus.OPEN).getId();
        long claimed = data.slotOf(owner.clinicId(), owner.serviceId(), SlotStatus.CLAIMED).getId();
        long expired = data.slotOf(owner.clinicId(), owner.serviceId(), SlotStatus.EXPIRED).getId();
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        long foreign = createSlot(other, "Dr. Autre", "2027-01-16T14:30:00Z", "2027-01-16T15:00:00Z");

        String ics = feed(feedToken(owner));

        assertThat(ics).endsWith("END:VCALENDAR\r\n");
        assertThat(ics.replace("\r\n", "")).doesNotContain("\r", "\n");
        assertThat(ics.split("\r\n")).allSatisfy(line ->
                assertThat(line.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75));

        List<String> lines = Arrays.asList(ics.replace("\r\n ", "").split("\r\n"));
        assertThat(lines).startsWith(
                "BEGIN:VCALENDAR",
                "VERSION:2.0",
                "PRODID:-//CreneauLibre//Calendar//EN",
                "CALSCALE:GREGORIAN",
                "METHOD:PUBLISH",
                "X-WR-CALNAME:Clinique A\\, B\\; C\\\\D",
                "X-WR-TIMEZONE:America/Toronto",
                "BEGIN:VEVENT",
                "UID:slot-" + first + "@creneaulibre",
                "DTSTAMP:20270115T120000Z",
                "DTSTART:20270115T090000Z",
                "DTEND:20270715T150000Z",
                "SUMMARY:Consultation générale - Dre. Côté\\, MD\\; \\\\ chef\\nBureau 2 (BOOKED)");
        assertThat(lines).filteredOn(line -> line.startsWith("UID:")).containsExactly(
                "UID:slot-" + first + "@creneaulibre",
                "UID:slot-" + open + "@creneaulibre",
                "UID:slot-" + claimed + "@creneaulibre",
                "UID:slot-" + later + "@creneaulibre");
        assertThat(ics).doesNotContain("slot-" + expired + "@", "slot-" + foreign + "@");
        assertThat(lines).filteredOn(line -> line.startsWith("DESCRIPTION:")).hasSize(4)
                .first().asString().contains("Dre. Côté\\, MD\\; \\\\ chef\\nBureau 2\\n");
        assertThat(lines).filteredOn("BEGIN:VEVENT"::equals).hasSize(4);
        assertThat(lines).filteredOn("END:VEVENT"::equals).hasSize(4);
    }

    /** The link is shared with third-party calendars: it must not leak personal information about patients. */
    @Test
    void neverExposesPatients() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        long slot = createSlot(owner, "Dr. Roy", "2027-01-16T14:30:00Z", "2027-01-16T15:00:00Z");
        createdId(postAs(owner.token(), owner.path("/waitlist"), entryBody(owner.serviceId(), "Marie Gagnon")));
        postAs(owner.token(), owner.path("/slots/" + slot + "/cancel"), null).andExpect(status().isOk());
        String offer = read(getAs(owner.token(), owner.path("/slots/" + slot + "/offers")))
                .get(0).get("token").asText();
        postAs(null, "/api/public/offers/" + offer + "/claim", null).andExpect(status().isOk());

        assertThat(feed(feedToken(owner))).contains("(CLAIMED)").doesNotContain("Marie", "Gagnon", "p@example.com");
    }

    private String feedToken(Session session) throws Exception {
        return read(getAs(session.token(), session.path("/calendar")).andExpect(status().isOk()))
                .get("token").asText();
    }

    private long createSlot(Session session, String practitioner, String startsAt, String endsAt) throws Exception {
        return createdId(postAs(session.token(), session.path("/slots"), """
                {"serviceId": %d, "practitionerName": "%s", "startsAt": "%s", "endsAt": "%s"}
                """.formatted(session.serviceId(), practitioner, startsAt, endsAt)));
    }

    private String feed(String token) throws Exception {
        MockHttpServletResponse response = getAs(null, "/api/public/calendar/" + token + ".ics")
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                // Without an explicit name, Spring would make browsers save the file as f.txt.
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"creneaulibre.ics\""))
                .andReturn().getResponse();
        assertThat(MediaType.parseMediaType(response.getContentType()))
                .isEqualTo(MediaType.parseMediaType("text/calendar; charset=utf-8"));
        return response.getContentAsString(StandardCharsets.UTF_8);
    }
}
