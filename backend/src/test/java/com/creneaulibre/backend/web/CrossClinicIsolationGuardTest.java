package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Guard: a clinic never reaches the data of another one. The routes are discovered from Spring MVC, so a new route under
 * /api/clinics/{clinicId} is exercised without being registered here. Each one is called three times over:
 *
 * <ol>
 *   <li>on the path of the victim, with the tokens of the attacker: refused by SecurityConfig;
 *   <li>on the path of the attacker, with the ids of the victim: refused by the clinic checks of the services, which
 *       the first call never reaches;
 *   <li>on the path of the victim, with its own token: accepted. Without this control, a wrong id or an invalid body
 *       could make the two other calls pass for a bad reason.
 * </ol>
 *
 * A new route with an unknown path variable or body field fails the control until {@link Victim#ids} or {@link #body}
 * knows it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CrossClinicIsolationGuardTest extends ApiTestSupport {

    private static final String CLINICS = "/api/clinics";
    private static final Pattern VARIABLE = Pattern.compile("\\{\\*?([^:}]+)(?::[^}]*)?}");
    private static final Pattern CLINIC_ROUTE = Pattern.compile("/api/clinics/\\{clinicId}(/.*)?");

    /** The only refusal accepted by the control: Stripe is deliberately not configured in the tests. */
    private static final String NO_BILLING = "BILLING_NOT_CONFIGURED";

    /**
     * In the names and emails that {@link #victim} chooses: clinic (and the slug derived from its name), accounts,
     * invitation, practitioners and patients. Not in the email of the patients, nor in the default service: a response
     * that reveals only those is not detected by the marker. Never in the data of the attacker nor in {@link #body}.
     */
    private static final String MARKER = "victimsdottir";

    record Route(HttpMethod method, String pattern) {

        List<String> variables() {
            return VARIABLE.matcher(pattern).results().map(match -> match.group(1)).toList();
        }

        /** Whether the path refers to something inside the clinic. */
        boolean isNested() {
            return variables().size() > 1;
        }

        String path(long clinicId, Map<String, Object> ids) {
            return VARIABLE.matcher(pattern).replaceAll(match -> Matcher.quoteReplacement(
                    match.group(1).equals("clinicId")
                            ? Long.toString(clinicId)
                            // 1 lets the refusals be checked anyway; the control then fails, as it must.
                            : String.valueOf(ids.getOrDefault(match.group(1), 1))));
        }

        @Override
        public String toString() {
            return method + " " + pattern;
        }
    }

    /** @param ids real ids of the clinic, by path variable */
    private record Victim(Session owner, Map<String, Object> ids, List<String> secrets) {
    }

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void discoversTheRoutesOfAClinic() {
        // One per controller: enough to notice that the discovery itself is broken.
        assertThat(routes().map(Route::toString)).contains(
                "GET /api/clinics/{clinicId}/billing",
                "POST /api/clinics/{clinicId}/calendar/import-ics",
                "PATCH /api/clinics/{clinicId}/contact",
                "PUT /api/clinics/{clinicId}/services/{serviceId}",
                "POST /api/clinics/{clinicId}/slots/{slotId}/cancel",
                "DELETE /api/clinics/{clinicId}/staff/{userId}",
                "POST /api/clinics/{clinicId}/waitlist/{entryId}/cancel",
                "POST /api/clinics/{clinicId}/waitlist/{entryId}/consent");
        // SecurityConfig and this test both rely on the name of the variable.
        assertThat(patterns().filter(pattern -> pattern.startsWith(CLINICS)))
                .allMatch(pattern -> CLINIC_ROUTE.matcher(pattern).matches());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("routes")
    void anotherClinicIsRefusedOnThePathOfTheVictim(Route route) throws Exception {
        Victim victim = victim();
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        Session staff = addStaff(owner, "reception@rosemont.ca");
        Map<String, Object> before = dataOf(victim);

        for (Session attacker : List.of(owner, staff)) {
            MockHttpServletResponse response = call(route, attacker.token(), victim.owner().clinicId(), victim);
            assertThat(response.getStatus()).as(describe(route, response)).isIn(403, 404);
            assertNothingRevealed(route, response, victim);
            if (route.method().equals(HttpMethod.GET)) {
                // Spring MVC also maps HEAD to every GET.
                Route head = new Route(HttpMethod.HEAD, route.pattern());
                assertThat(call(head, attacker.token(), victim.owner().clinicId(), victim).getStatus())
                        .as(head.toString()).isIn(403, 404);
            }
        }

        assertThat(dataOf(victim)).isEqualTo(before);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("routes")
    void theIdsOfTheVictimAreRefusedOnThePathOfAnotherClinic(Route route) throws Exception {
        Victim victim = victim();
        Session attacker = register("Clinique Rosemont", "admin@rosemont.ca");
        Map<String, Object> before = dataOf(victim);

        MockHttpServletResponse response = call(route, attacker.token(), attacker.clinicId(), victim);

        if (route.isNested()) {
            assertThat(response.getStatus()).as(describe(route, response)).isIn(403, 404);
        } else {
            // The attacker may use its own clinic, as long as nothing of the victim is involved.
            assertAnswered(route, response, 403, 404);
        }
        assertNothingRevealed(route, response, victim);
        assertThat(dataOf(victim)).isEqualTo(before);
        for (String table : List.of("slots", "waitlist_entries")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table
                    + " t JOIN services s ON s.id = t.service_id WHERE s.clinic_id <> t.clinic_id", Integer.class))
                    .as("%s: %s linked to the service of another clinic", route, table).isZero();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("routes")
    void theSameRequestIsAcceptedFromTheVictimItself(Route route) throws Exception {
        Victim victim = victim();
        assertThat(victim.ids().keySet()).as("path variables with a real id").containsAll(
                route.variables().stream().filter(name -> !name.equals("clinicId")).toList());

        assertAnswered(route, call(route, victim.owner().token(), victim.owner().clinicId(), victim));
    }

    /** Every (method, pattern) pair under /api/clinics/{clinicId}. */
    Stream<Route> routes() {
        return mappings.getHandlerMethods().keySet().stream()
                .flatMap(info -> info.getPatternValues().stream()
                        .filter(pattern -> CLINIC_ROUTE.matcher(pattern).matches())
                        .flatMap(pattern -> methods(info).map(method -> new Route(method, pattern))))
                .sorted(Comparator.comparing(Route::pattern).thenComparing(route -> route.method().name()));
    }

    private Stream<String> patterns() {
        return mappings.getHandlerMethods().keySet().stream().flatMap(info -> info.getPatternValues().stream());
    }

    private static Stream<HttpMethod> methods(RequestMappingInfo info) {
        var declared = info.getMethodsCondition().getMethods();
        // A mapping without any method answers to all of them.
        return declared.isEmpty()
                ? Stream.of(HttpMethod.GET, HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE)
                : declared.stream().map(RequestMethod::asHttpMethod);
    }

    private MockHttpServletResponse call(Route route, String token, long clinicId, Victim victim) throws Exception {
        boolean hasBody = !List.of(HttpMethod.GET, HttpMethod.HEAD).contains(route.method());
        return send(request(route.method(), route.path(clinicId, victim.ids())), token,
                hasBody ? body(victim.owner().serviceId()) : null).andReturn().getResponse();
    }

    /** Valid for all the routes at once, as each one ignores the fields that it does not know. */
    private String body(long serviceId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("serviceId", serviceId);
        body.put("practitionerName", "Dr. Roy");
        body.put("startsAt", "2027-01-20T14:00:00Z");
        body.put("endsAt", "2027-01-20T14:30:00Z");
        body.put("patientName", "Paul");
        body.put("patientEmail", "paul@example.com");
        body.put("patientPhone", "+15145550123");
        body.put("notifyChannel", "BOTH");
        body.put("smsConsentAttested", true);
        body.put("emailConsentAttested", true);
        body.put("channel", "EMAIL");
        body.put("consentAttested", true);
        body.put("name", "Orthodontie");
        body.put("durationMinutes", 30);
        body.put("priceCents", 1000);
        body.put("email", "nouveau@example.com");
        body.put("plan", "SOLO");
        body.put("address", "1 rue Principale");
        body.put("phone", "514-555-0123");
        body.put("icsContent", "BEGIN:VCALENDAR\nBEGIN:VEVENT\nDTSTART:20270121T140000Z\nDTEND:20270121T143000Z\n"
                + "END:VEVENT\nEND:VCALENDAR");
        return json.writeValueAsString(body);
    }

    private Victim victim() throws Exception {
        Session owner = register("Clinique " + MARKER, "owner@" + MARKER + ".example");
        addStaff(owner, "staff@" + MARKER + ".example");
        String invitation = invite(owner, "invited@" + MARKER + ".example");

        // One slot already offered to a patient, then a BOOKED slot and a WAITING patient, which can be cancelled.
        addPatient(owner, "Offered");
        long offered = addSlot(owner);
        postAs(owner.token(), owner.path("/slots/" + offered + "/cancel"), null);
        Map<String, Object> offer = jdbc.queryForMap("SELECT id, token FROM slot_offers WHERE slot_id = ?", offered);

        Map<String, Object> ids = new LinkedHashMap<>();
        ids.put("serviceId", owner.serviceId());
        ids.put("slotId", addSlot(owner));
        ids.put("entryId", addPatient(owner, "Waiting"));
        ids.put("offerId", offer.get("id"));
        ids.put("userId", jdbc.queryForObject(
                "SELECT id FROM users WHERE clinic_id = ? AND role = 'STAFF'", Long.class, owner.clinicId()));
        ids.put("invitationId", jdbc.queryForObject(
                "SELECT id FROM staff_invitations WHERE token = ?", Long.class, invitation));
        List<String> secrets = new ArrayList<>(List.of(MARKER, invitation, offer.get("token").toString()));
        // Whoever has one of them can unsubscribe the patient.
        secrets.addAll(jdbc.queryForList(
                "SELECT unsubscribe_token FROM waitlist_entries WHERE clinic_id = ?", String.class, owner.clinicId()));
        assertThat(secrets).hasSize(5).doesNotContainNull();
        return new Victim(owner, ids, secrets);
    }

    private long addSlot(Session clinic) throws Exception {
        return createdId(postAs(clinic.token(), clinic.path("/slots"), """
                {"serviceId": %d, "practitionerName": "Dr. %s",
                 "startsAt": "2027-01-16T14:30:00Z", "endsAt": "2027-01-16T15:00:00Z"}
                """.formatted(clinic.serviceId(), MARKER)));
    }

    private long addPatient(Session clinic, String name) throws Exception {
        return createdId(postAs(clinic.token(), clinic.path("/waitlist"),
                entryBody(clinic.serviceId(), name + " " + MARKER)));
    }

    /** All the rows of the clinic, by table. */
    private Map<String, Object> dataOf(Victim victim) {
        long clinicId = victim.owner().clinicId();
        Map<String, Object> rows = new LinkedHashMap<>();
        rows.put("clinics", jdbc.queryForList("SELECT * FROM clinics WHERE id = ?", clinicId));
        for (String table : List.of(
                "users", "services", "waitlist_entries", "slots", "staff_invitations", "audit_logs")) {
            rows.put(table, jdbc.queryForList(
                    "SELECT * FROM " + table + " WHERE clinic_id = ? ORDER BY id", clinicId));
        }
        rows.put("slot_offers", jdbc.queryForList("""
                SELECT o.* FROM slot_offers o JOIN slots s ON s.id = o.slot_id WHERE s.clinic_id = ? ORDER BY o.id
                """, clinicId));
        rows.put("sms_dispatches", jdbc.queryForList("""
                SELECT d.* FROM sms_dispatches d JOIN waitlist_entries e ON e.id = d.waitlist_entry_id
                WHERE e.clinic_id = ? ORDER BY d.id
                """, clinicId));
        // As text: the drivers may return types that are only equal by reference.
        rows.replaceAll((table, found) -> found.toString());
        return rows;
    }

    private static void assertNothingRevealed(Route route, MockHttpServletResponse response, Victim victim)
            throws Exception {
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).as(route.toString())
                .doesNotContainIgnoringCase(victim.secrets().toArray(String[]::new));
    }

    /** 2xx, or one of the given refusals. In particular, a 400 means that {@link #body} is no longer valid. */
    private void assertAnswered(Route route, MockHttpServletResponse response, int... refusals) throws Exception {
        List<Integer> accepted = new ArrayList<>(List.of(200, 201, 204));
        for (int refusal : refusals) {
            accepted.add(refusal);
        }
        if (response.getStatus() == 503) {
            JsonNode error = json.readTree(response.getContentAsString(StandardCharsets.UTF_8));
            assertThat(error.path("code").asText()).as(describe(route, response)).isEqualTo(NO_BILLING);
            return;
        }
        assertThat(response.getStatus()).as(describe(route, response)).isIn(accepted);
    }

    private static String describe(Route route, MockHttpServletResponse response) throws Exception {
        return route + " answered " + response.getStatus() + " "
                + response.getContentAsString(StandardCharsets.UTF_8);
    }

    /**
     * Rule 3 for GET /api/slots/{slotId}/deliveries, which is not under /api/clinics/{clinicId}:
     * another clinic's slot and an unknown slot must return the exact same 404 status and body.
     */
    @Test
    void slotDeliveriesIsolatesClinicsWithIdentical404() throws Exception {
        Victim victim = victim();
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        Session staff = addStaff(owner, "reception@rosemont.ca");
        Map<String, Object> before = dataOf(victim);
        long victimSlotId = ((Number) victim.ids().get("slotId")).longValue();
        Route route = new Route(HttpMethod.GET, "/api/slots/{slotId}/deliveries");

        for (Session attacker : List.of(owner, staff)) {
            MockHttpServletResponse foreign = mockMvc.perform(
                            request(HttpMethod.GET, "/api/slots/" + victimSlotId + "/deliveries")
                                    .header("Authorization", "Bearer " + attacker.token()))
                    .andReturn().getResponse();
            MockHttpServletResponse unknown = mockMvc.perform(
                            request(HttpMethod.GET, "/api/slots/999999999/deliveries")
                                    .header("Authorization", "Bearer " + attacker.token()))
                    .andReturn().getResponse();

            assertThat(foreign.getStatus()).isEqualTo(404);
            assertThat(unknown.getStatus()).isEqualTo(404);
            assertThat(foreign.getContentAsString(StandardCharsets.UTF_8))
                    .isEqualTo(unknown.getContentAsString(StandardCharsets.UTF_8));
            assertNothingRevealed(route, foreign, victim);

            MockHttpServletResponse head = mockMvc.perform(
                            request(HttpMethod.HEAD, "/api/slots/" + victimSlotId + "/deliveries")
                                    .header("Authorization", "Bearer " + attacker.token()))
                    .andReturn().getResponse();
            assertThat(head.getStatus()).isEqualTo(404);
        }

        // Control: the victim itself gets 200 on its own slot.
        MockHttpServletResponse own = mockMvc.perform(
                        request(HttpMethod.GET, "/api/slots/" + victimSlotId + "/deliveries")
                                .header("Authorization", "Bearer " + victim.owner().token()))
                .andReturn().getResponse();
        assertThat(own.getStatus()).isEqualTo(200);
        assertThat(dataOf(victim)).isEqualTo(before);
    }
}
