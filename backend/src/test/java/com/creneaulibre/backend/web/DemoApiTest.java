package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;

/** POST /api/auth/demo: an isolated clinic, already filled with data, for each visitor. */
class DemoApiTest extends ApiTestSupport {

    private static final String DEMO = "/api/auth/demo";
    private static final String CLINIC_NAME = "Clinique Dentaire Saint-Laurent (Démo)";

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void opensASessionAsTheOwnerOfANewClinic() throws Exception {
        ResultActions result = postAs(null, DEMO, null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$.token", matchesPattern("[\\w-]+\\.[\\w-]+\\.[\\w-]+")))
                .andExpect(jsonPath("$.clinicId").isNumber())
                .andExpect(jsonPath("$.clinicSlug", matchesPattern("demo-[0-9a-f]{8}")))
                .andExpect(jsonPath("$.clinicName").value(CLINIC_NAME))
                .andExpect(jsonPath("$.email", matchesPattern("demo-[0-9a-f]{8}@demo\\.creneaulibre\\.ca")))
                .andExpect(jsonPath("$.role").value("OWNER"));
        JsonNode auth = read(result);
        Cookie cookie = result.andReturn().getResponse().getCookie("creneaulibre_session");
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getValue()).isEqualTo(auth.get("token").asText());

        String me = """
                {"clinicId": %d, "clinicSlug": "%s", "clinicName": "%s", "email": "%s", "role": "OWNER",
                 "subscriptionPlan": "TRIAL", "subscriptionStatus": "TRIALING", "trialEndsAt": "2027-01-29T12:00:00Z",
                 "address": "1420, boul. Saint-Martin Ouest, bureau 204, Laval (QC)", "phone": "450-555-0194", "adminAccount": false}
                """.formatted(auth.get("clinicId").asLong(), auth.get("clinicSlug").asText(), CLINIC_NAME,
                auth.get("email").asText());
        getAs(cookie.getValue(), "/api/auth/me").andExpect(status().isOk())
                .andExpect(content().json(me, JsonCompareMode.STRICT));
        mockMvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isOk())
                .andExpect(content().json(me, JsonCompareMode.STRICT));
        mockMvc.perform(get("/api/clinics/" + auth.get("clinicId").asLong() + "/slots").cookie(cookie))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT password_hash FROM users", String.class)).startsWith("$2");
        assertThat(jdbc.queryForMap("SELECT timezone, calendar_feed_token FROM clinics"))
                .containsEntry("timezone", "America/Toronto")
                .hasEntrySatisfying("calendar_feed_token",
                        token -> assertThat((String) token).matches("[0-9a-f]{64}"));
    }

    @Test
    void onlyTheClinicsOfTheDemoEndpointAreFlagged() throws Exception {
        Session demo = demo();
        Session normal = register("Clinique Rosemont", "admin@rosemont.ca");

        assertThat(isDemo(demo)).isTrue();
        assertThat(isDemo(normal)).isFalse();
    }

    @Test
    void acceptsAnEmptyJsonBody() throws Exception {
        postAs(null, DEMO, "{}").andExpect(status().isCreated());
        postAs(null, DEMO, "").andExpect(status().isCreated());
    }

    @Test
    void seedsTheServicesWithTheirPrices() throws Exception {
        Session demo = demo();

        JsonNode services = read(getAs(demo.token(), demo.path("/services")).andExpect(status().isOk()));

        assertThat(services).extracting(service -> service.get("name").asText() + "|"
                + service.get("durationMinutes").asInt() + "|" + service.get("priceCents").asInt())
                .containsExactly("Nettoyage & examen dentaire|60|12500", "Urgence / douleur dentaire|30|9500",
                        "Blanchiment express|45|18000");
    }

    @Test
    void seedsFiveWaitingPatientsWhoConsented() throws Exception {
        Session demo = demo();
        List<Long> serviceIds = ids(read(getAs(demo.token(), demo.path("/services"))));

        JsonNode entries = read(getAs(demo.token(), demo.path("/waitlist")).andExpect(status().isOk()));

        assertThat(entries).filteredOn(entry -> entry.get("status").asText().equals("WAITING")).hasSize(5);
        assertThat(entries).filteredOn(entry -> entry.get("status").asText().equals("CLAIMED")).hasSize(3);
        assertThat(entries).hasSize(8).allSatisfy(entry -> {
            assertThat(Instant.parse(entry.get("consentGivenAt").asText())).isBeforeOrEqualTo(NOW);
            assertThat(entry.get("emailStatus").asText()).isEqualTo("OK");
            assertThat(entry.get("smsStatus").asText()).isEqualTo("NOT_PROVIDED");
            assertThat(entry.get("patientEmail").asText()).endsWith(".example");
            assertThat(serviceIds).contains(entry.get("serviceId").asLong());
        });
        assertThat(entries).extracting(entry -> entry.get("patientEmail").asText()).doesNotHaveDuplicates();
    }

    @Test
    void seedsClaimedAndOpenSlots() throws Exception {
        Session demo = demo();
        List<Long> serviceIds = ids(read(getAs(demo.token(), demo.path("/services"))));

        JsonNode claimed = read(getAs(demo.token(), demo.path("/slots?status=CLAIMED")));
        JsonNode open = read(getAs(demo.token(), demo.path("/slots?status=OPEN")));

        assertThat(read(getAs(demo.token(), demo.path("/slots")))).hasSize(5);
        assertThat(claimed).extracting(slot -> slot.get("serviceId").asLong())
                .containsExactlyInAnyOrderElementsOf(serviceIds);
        assertThat(open).hasSize(2).allSatisfy(slot ->
                assertThat(Instant.parse(slot.get("startsAt").asText())).isAfter(NOW));
        // Each claimed slot, its winning offer and its patient are consistent with each other.
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(DISTINCT e.id) FROM slots s
                JOIN slot_offers o ON o.slot_id = s.id AND o.waitlist_entry_id = s.claimed_by_entry_id
                JOIN waitlist_entries e ON e.id = s.claimed_by_entry_id AND e.service_id = s.service_id
                WHERE s.status = 'CLAIMED' AND o.status = 'CLAIMED' AND e.status = 'CLAIMED'
                """, Integer.class)).isEqualTo(3);
    }

    @Test
    void showsTheRevenueSavedThisMonth() throws Exception {
        Session demo = demo();

        getAs(demo.token(), demo.path("/billing")).andExpect(status().isOk())
                .andExpect(jsonPath("$.filledSlotsThisMonth").value(3))
                .andExpect(jsonPath("$.savedRevenueCentsThisMonth").value(40_000))
                .andExpect(jsonPath("$.activeWaitlistCount").value(5));
    }

    @Test
    void eachCallCreatesAnIsolatedClinic() throws Exception {
        JsonNode first = read(postAs(null, DEMO, null).andExpect(status().isCreated()));
        JsonNode second = read(postAs(null, DEMO, null).andExpect(status().isCreated()));

        for (String field : List.of("clinicId", "clinicSlug", "email", "token")) {
            assertThat(first.get(field)).as(field).isNotEqualTo(second.get(field));
        }
        for (String suffix : List.of("/services", "/waitlist", "/slots")) {
            String firstPath = "/api/clinics/" + first.get("clinicId").asLong() + suffix;
            String secondPath = "/api/clinics/" + second.get("clinicId").asLong() + suffix;
            List<Long> firstIds = ids(read(getAs(first.get("token").asText(), firstPath)));
            assertThat(firstIds).isNotEmpty()
                    .doesNotContainAnyElementsOf(ids(read(getAs(second.get("token").asText(), secondPath))));
            getAs(first.get("token").asText(), secondPath).andExpect(error(403, "FORBIDDEN"));
        }
    }

    private Boolean isDemo(Session session) {
        return jdbc.queryForObject("SELECT is_demo FROM clinics WHERE id = ?", Boolean.class, session.clinicId());
    }

    private static List<Long> ids(JsonNode items) {
        List<Long> ids = new ArrayList<>();
        items.forEach(item -> ids.add(item.get("id").asLong()));
        return ids;
    }
}
