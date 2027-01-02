package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.UserRole;
import com.creneaulibre.backend.security.JwtProperties;
import com.creneaulibre.backend.security.TokenService;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityManagerFactory;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import org.hamcrest.Matchers;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** GET /api/admin/stats: 401 without a session, and a 404 for any other caller who is not an administrator. */
@TestPropertySource(properties = {
        "app.admin.emails=  Boss@CreneauLibre.example , ,ops@creneaulibre.example",
        "app.admin.stats-token=" + AdminStatsApiTest.TOKEN})
@ExtendWith(OutputCaptureExtension.class)
class AdminStatsApiTest extends ApiTestSupport {

    static final String TOKEN = "test-stats-token-0123456789-abcd";

    private static final String STATS = "/api/admin/stats";
    private static final String TOKEN_HEADER = "X-Admin-Token";
    private static final String BOSS = "boss@creneaulibre.example";
    private static final String OPS = "ops@creneaulibre.example";

    /** Activity dates, as stored in the database, in UTC. */
    private static final String EARLY = "2026-12-01 10:00:00";
    private static final String LATE = "2026-12-28 14:00:00";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TokenService tokens;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    // --- Access ---

    @Test
    void requiresASessionOrTheAdminToken() throws Exception {
        mockMvc.perform(get(STATS)).andExpect(unauthorized());
        mockMvc.perform(get(STATS).header(HttpHeaders.AUTHORIZATION, "Basic Ym9zczpib3Nz")).andExpect(unauthorized());
        // Same answer for other methods and paths, which must not reveal the routes, for example with a 405.
        mockMvc.perform(post(STATS)).andExpect(unauthorized());
        mockMvc.perform(options(STATS)).andExpect(unauthorized());
        mockMvc.perform(head(STATS)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin")).andExpect(unauthorized());
        mockMvc.perform(get("/api/admin/unknown")).andExpect(unauthorized());
    }

    @Test
    void answersLikeAnyProtectedRouteWithoutASession() throws Exception {
        String expected = getAs(null, "/api/auth/me").andExpect(unauthorized())
                .andReturn().getResponse().getContentAsString();

        getAs(null, STATS).andExpect(content().string(expected));
    }

    @Test
    void isHiddenFromOrdinaryUsers() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        Session staff = addStaff(owner, "staff@rosemont.ca");

        for (Session session : List.of(owner, staff, demo())) {
            getAs(session.token(), STATS).andExpect(hidden());
            mockMvc.perform(get(STATS).cookie(cookie(session.token()))).andExpect(hidden());
            // Neither do other methods and paths reveal the routes, for example with a 405.
            postAs(session.token(), STATS, null).andExpect(hidden());
            getAs(session.token(), "/api/admin/unknown").andExpect(hidden());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-a-jwt", "a.b.c", "", "with space", "é@!"})
    void refusesMalformedTokens(String token) throws Exception {
        getAs(token, STATS).andExpect(unauthorized());
        mockMvc.perform(get(STATS).cookie(cookie(token))).andExpect(unauthorized());
    }

    @Test
    void refusesForgedOrExpiredTokensOfAnAdmin() throws Exception {
        Session boss = register("CreneauLibre", BOSS);
        String[] parts = boss.token().split("\\.");
        String forged = parts[0] + "." + parts[1] + "." + "A".repeat(43);
        String unsigned = "eyJhbGciOiJub25lIn0." + parts[1] + ".";

        getAs(forged, STATS).andExpect(unauthorized());
        getAs(unsigned, STATS).andExpect(unauthorized());
        getAs(expiredToken(boss), STATS).andExpect(unauthorized());
        mockMvc.perform(get(STATS).cookie(cookie(expiredToken(boss)))).andExpect(unauthorized());
        // Like everywhere else, a refused header is not made up for by a valid cookie.
        mockMvc.perform(get(STATS).header(HttpHeaders.AUTHORIZATION, "Bearer " + forged)
                .cookie(cookie(boss.token()))).andExpect(unauthorized());
    }

    @Test
    void refusesAnAdminWhoIsDeletedOrNoLongerInTheClinicOfTheToken() throws Exception {
        Session boss = register("CreneauLibre", BOSS);
        Session other = register("Clinique Rosemont", "admin@rosemont.ca");
        getAs(tokens.issue(userId(BOSS), other.clinicId(), UserRole.OWNER), STATS).andExpect(unauthorized());
        getAs(boss.token(), STATS).andExpect(status().isOk());

        jdbc.update("DELETE FROM users WHERE email = ?", BOSS);

        getAs(boss.token(), STATS).andExpect(unauthorized());
        mockMvc.perform(get(STATS).cookie(cookie(boss.token()))).andExpect(unauthorized());
    }

    @Test
    void followsTheCurrentEmailOfTheUser() throws Exception {
        Session boss = register("CreneauLibre", BOSS);

        jdbc.update("UPDATE users SET email = 'former@creneaulibre.example' WHERE email = ?", BOSS);

        getAs(boss.token(), STATS).andExpect(hidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "wrong", TOKEN + "x", "TEST-STATS-TOKEN-0123456789-ABCD"})
    void isHiddenFromAWrongAdminToken(String token) throws Exception {
        mockMvc.perform(get(STATS).header(TOKEN_HEADER, token)).andExpect(hidden());
        mockMvc.perform(post(STATS).header(TOKEN_HEADER, token)).andExpect(hidden());

        // The header alone decides: no session makes up for it, not even the one of an administrator.
        Session boss = register("CreneauLibre", BOSS);
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        for (String jwt : List.of(boss.token(), owner.token(), "stale")) {
            mockMvc.perform(get(STATS).header(TOKEN_HEADER, token)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)).andExpect(hidden());
            mockMvc.perform(get(STATS).header(TOKEN_HEADER, token).cookie(cookie(jwt))).andExpect(hidden());
        }
    }

    @Test
    void theAdminTokenIsNotAcceptedElsewhere() throws Exception {
        getAs(TOKEN, STATS).andExpect(unauthorized());
        mockMvc.perform(get(STATS).param(TOKEN_HEADER, TOKEN)).andExpect(unauthorized());
        mockMvc.perform(get("/api/auth/me").header(TOKEN_HEADER, TOKEN)).andExpect(error(401, "UNAUTHORIZED"));
    }

    @Test
    void isOpenToAnAdminWithEitherFormOfTheSession() throws Exception {
        Session boss = register("CreneauLibre", BOSS);

        getAs(boss.token(), STATS).andExpect(status().isOk());
        mockMvc.perform(get(STATS).cookie(cookie(boss.token()))).andExpect(status().isOk());

        // The case of the stored email does not matter either.
        jdbc.update("UPDATE users SET email = 'BOSS@creneaulibre.EXAMPLE' WHERE email = ?", BOSS);
        getAs(boss.token(), STATS).andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.internalClinics").value(1));
    }

    @Test
    void isHiddenFromAListedStaffMember() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        Session ops = addStaff(owner, OPS);

        getAs(ops.token(), STATS).andExpect(hidden());
        mockMvc.perform(get(STATS).cookie(cookie(ops.token()))).andExpect(hidden());
        getAs(owner.token(), STATS).andExpect(hidden());
    }

    @Test
    void isHiddenFromTheListedOwnerOfADemo() throws Exception {
        Session demo = demo();
        jdbc.update("UPDATE users SET email = ? WHERE clinic_id = ?", BOSS, demo.clinicId());

        getAs(demo.token(), STATS).andExpect(hidden());
        mockMvc.perform(get(STATS).cookie(cookie(demo.token()))).andExpect(hidden());
        statsWithToken().andExpect(jsonPath("$.totals.internalClinics").value(0))
                .andExpect(jsonPath("$.totals.realClinics").value(0));
    }

    /** The role and the clinic are those of the database, not the claims of the token. */
    @Test
    void followsTheCurrentRoleOfTheUser() throws Exception {
        Session boss = register("CreneauLibre", BOSS);
        getAs(boss.token(), STATS).andExpect(status().isOk());

        jdbc.update("UPDATE users SET role = 'STAFF' WHERE email = ?", BOSS);

        getAs(boss.token(), STATS).andExpect(hidden());
    }

    /** BOSS and OPS are listed, but have no account: nobody gets access through them. */
    @Test
    void listedEmailsWithoutAnAccountGiveNoAccess() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");

        getAs(owner.token(), STATS).andExpect(hidden());
        statsWithToken().andExpect(jsonPath("$.totals.internalClinics").value(0))
                .andExpect(jsonPath("$.totals.realClinics").value(1));
    }

    @Test
    void isOpenToTheAdminToken() throws Exception {
        statsWithToken().andExpect(status().isOk());
        // Whatever the session: stale, or of an ordinary user.
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        for (String jwt : List.of("stale", owner.token())) {
            mockMvc.perform(withToken(get(STATS)).header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt))
                    .andExpect(status().isOk());
            mockMvc.perform(withToken(get(STATS)).cookie(cookie(jwt))).andExpect(status().isOk());
        }
    }

    @Test
    void neverLogsTheAdminSettings(CapturedOutput output) throws Exception {
        statsWithToken().andExpect(status().isOk());
        mockMvc.perform(get(STATS).header(TOKEN_HEADER, "wrong-token-value")).andExpect(hidden());

        assertThat(output).doesNotContain(TOKEN).doesNotContain("wrong-token-value")
                .doesNotContainIgnoringCase(BOSS).doesNotContainIgnoringCase(OPS);
    }

    @Test
    void answersThePreflightOfTheAdminToken() throws Exception {
        mockMvc.perform(options(STATS)
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "x-admin-token"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
                        Matchers.containsStringIgnoringCase(TOKEN_HEADER)));
    }

    // --- Content ---

    @Test
    void anEmptyDatabaseHasOnlyZeros() throws Exception {
        JsonNode stats = read(statsWithToken().andExpect(status().isOk()));

        assertThat(stats.get("generatedAt").asText()).isEqualTo("2027-01-15T12:00:00Z");
        assertThat(stats.get("totals")).isEqualTo(json.readTree("""
                {"realClinics": 0, "internalClinics": 0, "activeDemoClinics": 0}
                """));
        assertThat(stats.get("realClinics")).isEmpty();
        assertThat(stats.get("internalClinics")).isEmpty();
        assertThat(stats.at("/demoSessions/last7Days").asInt(-1)).isZero();
        assertThat(stats.at("/demoSessions/last30Days").asInt(-1)).isZero();
        assertThat(stats.at("/demoSessions/daily")).hasSize(30)
                .allSatisfy(day -> assertThat(day.get("sessions").asInt(-1)).isZero());
        assertThat(stats.at("/demoSessions/daily/0/date").asText()).isEqualTo("2026-12-17");
        assertThat(stats.at("/demoSessions/daily/29/date").asText()).isEqualTo("2027-01-15");
    }

    @Test
    void demosAreOnlyCounted() throws Exception {
        demo();
        demo();
        register("Clinique Rosemont", "admin@rosemont.ca");

        statsWithToken().andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.activeDemoClinics").value(2))
                .andExpect(jsonPath("$.totals.realClinics").value(1))
                .andExpect(jsonPath("$.totals.internalClinics").value(0))
                .andExpect(jsonPath("$.realClinics[*].slug").value("clinique-rosemont"))
                .andExpect(jsonPath("$.internalClinics").isEmpty())
                .andExpect(jsonPath("$.demoSessions.last7Days").value(2))
                .andExpect(jsonPath("$.demoSessions.last30Days").value(2))
                .andExpect(jsonPath("$.demoSessions.daily[29].sessions").value(2));
    }

    @Test
    void onlyAClinicOwnedByAnAdminIsInternal() throws Exception {
        register("Owned By Admin", BOSS);
        addStaff(register("Staffed By Listed Email", "owner@staffed.example"), OPS);
        addStaff(register("Real", "owner@real.example"), "staff@real.example");

        JsonNode stats = read(statsWithToken().andExpect(status().isOk()));

        assertThat(stats.get("realClinics")).extracting(clinic -> clinic.get("slug").asText())
                .containsExactlyInAnyOrder("real", "staffed-by-listed-email");
        assertThat(stats.get("internalClinics")).extracting(clinic -> clinic.get("slug").asText())
                .containsExactly("owned-by-admin");
        assertThat(stats.at("/totals/realClinics").asInt()).isEqualTo(2);
        assertThat(stats.at("/totals/internalClinics").asInt()).isEqualTo(1);
        assertThat(stats.at("/internalClinics/0").properties()).hasSameSizeAs(stats.at("/realClinics/0").properties());
    }

    @Test
    void countsTheDataOfEachClinicWithoutMixingThem() throws Exception {
        Session busy = register("Busy", "owner@busy.example");
        addStaff(busy, "staff@busy.example");
        fill(busy);
        Session quiet = register("Quiet", "owner@quiet.example");
        setEveryDate(EARLY);
        jdbc.update("UPDATE clinics SET subscription_plan = 'SOLO', subscription_status = 'ACTIVE' WHERE id = ?",
                busy.clinicId());
        jdbc.update("UPDATE audit_logs SET created_at = ? WHERE clinic_id = ?", LATE, busy.clinicId());

        String clinics = """
                {"realClinics": [
                  {"id": %d, "name": "Busy", "slug": "busy", "createdAt": "2026-12-01T10:00:00Z", "plan": "SOLO",
                   "subscriptionStatus": "ACTIVE", "users": 2, "services": 2, "slots": 3, "waitlistEntries": 4,
                   "offersSent": 4, "offersClaimed": 1, "lastActivityAt": "2026-12-28T14:00:00Z"},
                  {"id": %d, "name": "Quiet", "slug": "quiet", "createdAt": "2026-12-01T10:00:00Z", "plan": "TRIAL",
                   "subscriptionStatus": "TRIALING", "users": 1, "services": 1, "slots": 0, "waitlistEntries": 0,
                   "offersSent": 0, "offersClaimed": 0, "lastActivityAt": "2026-12-01T10:00:00Z"}]}
                """.formatted(busy.clinicId(), quiet.clinicId());
        ResultActions result = statsWithToken().andExpect(status().isOk());
        JsonNode stats = read(result);

        assertThat(stats.get("realClinics")).isEqualTo(json.readTree(clinics).get("realClinics"));
        result.andExpect(content().json(clinics, JsonCompareMode.LENIENT));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "slots SET updated_at = '" + EARLY + "', created_at",
            "slots SET updated_at",
            "waitlist_entries SET created_at",
            "slot_offers SET sent_at",
            "slot_offers SET claimed_at",
            "audit_logs SET created_at",
            "clinics SET created_at"})
    void theLastActivityIsTheLatestOfAllTheDates(String column) throws Exception {
        fill(register("Busy", "owner@busy.example"));
        setEveryDate(EARLY);

        jdbc.update("UPDATE " + column + " = '" + LATE + "'");

        statsWithToken().andExpect(jsonPath("$.realClinics[0].lastActivityAt").value("2026-12-28T14:00:00Z"));
    }

    @Test
    void sortsByLastActivityThenById() throws Exception {
        long first = register("First", "owner@first.example").clinicId();
        long second = register("Second", "owner@second.example").clinicId();
        long third = register("Third", "owner@third.example").clinicId();
        long boss = register("Boss", BOSS).clinicId();
        long ops = register("Ops", OPS).clinicId();
        setEveryDate(EARLY);
        jdbc.update("UPDATE clinics SET created_at = ? WHERE id IN (?, ?)", LATE, first, boss);

        JsonNode stats = read(statsWithToken());

        assertThat(stats.get("realClinics")).extracting(clinic -> clinic.get("id").asLong())
                .containsExactly(first, third, second);
        assertThat(stats.get("internalClinics")).extracting(clinic -> clinic.get("id").asLong())
                .containsExactly(boss, ops);
    }

    @Test
    void neverReturnsAnyPersonalData() throws Exception {
        Session clinic = register("Busy", "owner@busy.example");
        fill(clinic);
        fill(register("CreneauLibre", BOSS));
        jdbc.update("UPDATE waitlist_entries SET patient_phone = '+15145550123'");
        jdbc.update("UPDATE clinics SET address = '12, rue Masson', phone = '514-555-0199'");

        String body = statsWithToken().andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$.realClinics[0].length()").value(13))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("Busy").doesNotContain("@", "Patient Zero", "+1514", "514-555", "rue Masson",
                "Dr. Tremblay", TOKEN);
        List<String> secrets = jdbc.queryForList(
                "SELECT token FROM slot_offers UNION SELECT calendar_feed_token FROM clinics", String.class);
        assertThat(secrets).hasSizeGreaterThan(2).allSatisfy(secret -> assertThat(body).doesNotContain(secret));
    }

    @Test
    void theNumberOfQueriesDoesNotDependOnTheNumberOfClinics() throws Exception {
        fill(register("A", "owner@a.example"));
        fill(register("B", BOSS));
        long forTwo = queriesOfStats();
        for (String name : List.of("C", "D", "E", "F")) {
            fill(register(name, "owner@" + name + ".example"));
        }

        assertThat(queriesOfStats()).isEqualTo(forTwo).isPositive();
    }

    private long queriesOfStats() throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            statsWithToken().andExpect(status().isOk());
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    /** One more service, 3 slots, 4 waitlist entries, 4 offers of which 1 is claimed, and at least 1 audit log. */
    private void fill(Session clinic) {
        jdbc.update("INSERT INTO services (clinic_id, name) VALUES (?, 'Whitening')", clinic.clinicId());
        Slot claimed = data.slotOf(clinic.clinicId(), clinic.serviceId(), SlotStatus.OPEN);
        SlotOffer winner = data.pendingOffer(claimed, "Patient Zero");
        data.offer(claimed, "Patient Zero", OfferStatus.SUPERSEDED, NOW);
        jdbc.update("UPDATE slot_offers SET status = 'CLAIMED', claimed_at = ? WHERE id = ?", EARLY, winner.getId());
        Slot open = data.slotOf(clinic.clinicId(), clinic.serviceId(), SlotStatus.OPEN);
        data.pendingOffer(open, "Patient Zero");
        data.offer(open, "Patient Zero", OfferStatus.EXPIRED, NOW);
        data.slotOf(clinic.clinicId(), clinic.serviceId(), SlotStatus.BOOKED);
        jdbc.update("INSERT INTO audit_logs (clinic_id, action, entity_type) VALUES (?, 'SLOT_CREATED', 'SLOT')",
                clinic.clinicId());
    }

    private void setEveryDate(String date) {
        jdbc.update("UPDATE clinics SET created_at = ?", date);
        jdbc.update("UPDATE slots SET created_at = ?, updated_at = ?", date, date);
        jdbc.update("UPDATE waitlist_entries SET created_at = ?", date);
        jdbc.update("UPDATE slot_offers SET sent_at = ?", date);
        jdbc.update("UPDATE slot_offers SET claimed_at = ? WHERE claimed_at IS NOT NULL", date);
        jdbc.update("UPDATE audit_logs SET created_at = ?", date);
    }

    private ResultActions statsWithToken() throws Exception {
        return mockMvc.perform(withToken(get(STATS)));
    }

    private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request) {
        return request.header(TOKEN_HEADER, TOKEN);
    }

    /** Issued a second too early to still be valid. */
    private String expiredToken(Session session) {
        Clock past = Clock.fixed(NOW.minus(jwtProperties.expiration()).minusSeconds(1), ZoneOffset.UTC);
        return new TokenService(jwtEncoder, jwtProperties, past)
                .issue(userId(BOSS), session.clinicId(), UserRole.OWNER);
    }

    private static Cookie cookie(String token) {
        return new Cookie("creneaulibre_session", token);
    }

    private Long userId(String email) {
        return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
    }

    /** Exactly the 401 of the protected routes. */
    private static ResultMatcher unauthorized() {
        return ResultMatcher.matchAll(
                error(401, "UNAUTHORIZED"),
                jsonPath("$.message").value("Authentification requise : jeton absent, invalide ou expiré."),
                header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"),
                header().doesNotExist(HttpHeaders.ALLOW));
    }

    /** Exactly the 404 of an unknown route, without any hint of an authentication. */
    private static ResultMatcher hidden() {
        return ResultMatcher.matchAll(
                error(404, "NOT_FOUND"),
                jsonPath("$.message").value("Ressource introuvable."),
                header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE),
                header().doesNotExist(HttpHeaders.ALLOW));
    }
}
