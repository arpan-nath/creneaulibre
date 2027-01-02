package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.domain.UserRole;
import com.creneaulibre.backend.security.TokenService;
import jakarta.servlet.http.Cookie;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;

/** Session cookie, GET /api/auth/me and POST /api/auth/logout (contract v1.5, section 2). */
class SessionCookieApiTest extends ApiTestSupport {

    private static final String COOKIE = "creneaulibre_session";
    private static final String ME = "/api/auth/me";
    private static final String FRONTEND = "http://localhost:3000";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TokenService tokens;

    @Test
    void registerAndLoginSetTheSessionCookieAndStillReturnTheToken() throws Exception {
        ResultActions registered = postAs(null, "/api/auth/register", """
                {"clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca", "password": "%s"}
                """.formatted(PASSWORD)).andExpect(status().isCreated());
        ResultActions loggedIn = postAs(null, "/api/auth/login", """
                {"email": "admin@rosemont.ca", "password": "%s"}
                """.formatted(PASSWORD)).andExpect(status().isOk());

        for (ResultActions result : List.of(registered, loggedIn)) {
            String token = read(result).get("token").asText();
            assertThat(cookieParts(result))
                    .startsWith(COOKIE + "=" + token)
                    .contains("Path=/api", "HttpOnly", "SameSite=Lax", "Max-Age=86400")
                    .doesNotContain("Secure");
        }
    }

    @Test
    void refusedCredentialsSetNoCookie() throws Exception {
        postAs(null, "/api/auth/login", "{\"email\": \"inconnu@rosemont.ca\", \"password\": \"mauvais-mdp\"}")
                .andExpect(error(401, "INVALID_CREDENTIALS"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void theCookieAloneAuthenticates() throws Exception {
        Session mine = register("Clinique Rosemont", "admin@rosemont.ca");
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        mockMvc.perform(get(mine.path("/services")).cookie(session(mine.token()))).andExpect(status().isOk());
        mockMvc.perform(get(other.path("/services")).cookie(session(mine.token())))
                .andExpect(error(403, "FORBIDDEN"));
        mockMvc.perform(get(mine.path("/services")).cookie(session("pas-un-jwt")))
                .andExpect(error(401, "UNAUTHORIZED"));
        mockMvc.perform(get(mine.path("/services")).cookie(session("")))
                .andExpect(error(401, "UNAUTHORIZED"));
        mockMvc.perform(get(mine.path("/services")).cookie(new Cookie("autre", mine.token())))
                .andExpect(error(401, "UNAUTHORIZED"));
    }

    @Test
    void theBearerHeaderHasPriorityOverTheCookie() throws Exception {
        Session mine = register("Clinique Rosemont", "admin@rosemont.ca");
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        send(get(mine.path("/services")).cookie(session(other.token())), mine.token(), null)
                .andExpect(status().isOk());
        send(get(mine.path("/services")).cookie(session("pas-un-jwt")), mine.token(), null)
                .andExpect(status().isOk());
        // An invalid header is refused: it never falls back to a valid cookie.
        send(get(mine.path("/services")).cookie(session(mine.token())), "pas-un-jwt", null)
                .andExpect(error(401, "UNAUTHORIZED"));
        send(get(mine.path("/services")).cookie(session(mine.token())), other.token(), null)
                .andExpect(error(403, "FORBIDDEN"));
    }

    @Test
    void meDescribesTheSessionAndTheTrial() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        String expected = """
                {"clinicId": %d, "clinicSlug": "clinique-rosemont", "clinicName": "Clinique Rosemont",
                 "email": "admin@rosemont.ca", "role": "OWNER", "subscriptionPlan": "TRIAL", "subscriptionStatus": "TRIALING",
                 "trialEndsAt": "2027-01-29T12:00:00Z", "address": null, "phone": null, "adminAccount": false}
                """.formatted(clinic.clinicId());

        getAs(clinic.token(), ME).andExpect(status().isOk())
                .andExpect(content().json(expected, JsonCompareMode.STRICT));
        mockMvc.perform(get(ME).cookie(session(clinic.token()))).andExpect(status().isOk())
                .andExpect(content().json(expected, JsonCompareMode.STRICT));
    }

    @Test
    void meRequiresAValidSession() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");

        getAs(null, ME).andExpect(error(401, "UNAUTHORIZED"))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        getAs("perime", ME).andExpect(error(401, "UNAUTHORIZED"));
        mockMvc.perform(get(ME).cookie(session("perime"))).andExpect(error(401, "UNAUTHORIZED"));

        // Valid signature, but the account no longer exists.
        jdbc.update("DELETE FROM clinics");
        getAs(clinic.token(), ME).andExpect(error(401, "UNAUTHORIZED"));
        getAs(tokens.issue(999_999L, 999_999L, UserRole.OWNER), ME).andExpect(error(401, "UNAUTHORIZED"));
    }

    @Test
    void logoutClearsTheCookieWithOrWithoutASession() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");

        for (ResultActions result : List.of(
                mockMvc.perform(post("/api/auth/logout")),
                mockMvc.perform(post("/api/auth/logout").cookie(session("perime"))),
                mockMvc.perform(post("/api/auth/logout").cookie(session(clinic.token()))))) {
            result.andExpect(status().isNoContent()).andExpect(content().string(""));
            assertThat(cookieParts(result))
                    .startsWith(COOKIE + "=")
                    .contains("Path=/api", "HttpOnly", "SameSite=Lax", "Max-Age=0")
                    .doesNotContain("Secure");
        }
    }

    @Test
    void theFrontendMaySendCredentials() throws Exception {
        mockMvc.perform(options(ME)
                        .header(HttpHeaders.ORIGIN, FRONTEND)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
        mockMvc.perform(get(ME).header(HttpHeaders.ORIGIN, FRONTEND))
                .andExpect(error(401, "UNAUTHORIZED"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
    }

    /** CSRF tokens are disabled: besides SameSite=Lax, foreign origins must be refused before any side effect. */
    @ParameterizedTest
    @ValueSource(strings = {"https://malveillant.example", "null"})
    void aForeignOriginCannotUseTheCookie(String origin) throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        long slot = createdId(postAs(clinic.token(), clinic.path("/slots"),
                slotBody(clinic.serviceId(), NOW.plusSeconds(3600).toString(), NOW.plusSeconds(7200).toString())));

        mockMvc.perform(post(clinic.path("/slots/" + slot + "/cancel"))
                        .cookie(session(clinic.token())).header(HttpHeaders.ORIGIN, origin))
                .andExpect(error(403, "CORS_REJECTED"));

        assertThat(jdbc.queryForObject("SELECT status FROM slots", String.class)).isEqualTo("BOOKED");
    }

    private static Cookie session(String token) {
        return new Cookie(COOKIE, token);
    }

    private static List<String> cookieParts(ResultActions result) {
        List<String> headers = result.andReturn().getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(headers).hasSize(1);
        return Arrays.asList(headers.getFirst().split("; "));
    }
}
