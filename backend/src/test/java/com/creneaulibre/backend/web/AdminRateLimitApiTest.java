package com.creneaulibre.backend.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.ratelimit.RateLimiter;
import java.net.URI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Default limit of the admin routes: 30 requests per minute and per address. The clock is frozen. */
@TestPropertySource(properties = {
        "app.rate-limit.enabled=true",
        "app.admin.emails=boss@creneaulibre.example",
        "app.admin.stats-token=" + AdminRateLimitApiTest.TOKEN,
        "spring.datasource.hikari.maximum-pool-size=4"})
class AdminRateLimitApiTest extends ApiTestSupport {

    static final String TOKEN = "rate-limit-test-token-0123456789";

    private static final String STATS = "/api/admin/stats";
    private static final String TOKEN_HEADER = "X-Admin-Token";
    private static final String IP = "203.0.113.7";
    private static final String OTHER_IP = "203.0.113.8";
    private static final int LIMIT = 30;

    @Autowired
    private RateLimiter limiter;

    @BeforeEach
    @AfterEach
    void reset() {
        limiter.reset();
    }

    @Test
    void refusesAnonymousCallersBeyondTheLimit() throws Exception {
        for (int i = 0; i < LIMIT; i++) {
            call(get(STATS), IP).andExpect(error(401, "UNAUTHORIZED"));
        }

        call(get(STATS), IP).andExpect(error(429, "TOO_MANY_REQUESTS"))
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
                .andExpect(jsonPath("$.message").value("Trop de requêtes. Veuillez réessayer dans 60 s."));
        call(get(STATS), OTHER_IP).andExpect(error(401, "UNAUTHORIZED"));
    }

    /** Beyond the limit, the answer no longer tells a right credential from a wrong one. */
    @Test
    void countsAllTheOutcomesTogetherAndThenHidesThem() throws Exception {
        String owner = register("Clinique Rosemont", "admin@rosemont.ca").token();
        String boss = register("CreneauLibre", "boss@creneaulibre.example").token();
        for (int i = 0; i < LIMIT / 5; i++) {
            call(get(STATS), IP).andExpect(status().isUnauthorized());
            call(get(STATS).header(TOKEN_HEADER, "wrong"), IP).andExpect(status().isNotFound());
            call(as(owner), IP).andExpect(status().isNotFound());
            call(as(boss), IP).andExpect(status().isOk());
            call(get(STATS).header(TOKEN_HEADER, TOKEN), IP).andExpect(status().isOk());
        }

        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
                get(STATS), get(STATS).header(TOKEN_HEADER, "wrong"), get(STATS).header(TOKEN_HEADER, TOKEN),
                as(owner), as(boss)}) {
            call(request, IP).andExpect(error(429, "TOO_MANY_REQUESTS"));
        }
    }

    @Test
    void allThePathsAndMethodsShareTheLimit() throws Exception {
        String[] paths = {"/api/admin", "/api/admin/", STATS + "/", "/api/admin/Stats", "/api/admin/unknown/path",
                "/api/%61dmin/stats"};
        for (int i = 0; i < LIMIT; i++) {
            URI path = URI.create(paths[i % paths.length]);
            call(i % 2 == 0 ? get(path) : post(path), IP).andExpect(status().isUnauthorized());
        }

        for (String path : paths) {
            call(get(URI.create(path)), IP).andExpect(error(429, "TOO_MANY_REQUESTS"));
        }
        call(get("/api/auth/me"), IP).andExpect(error(401, "UNAUTHORIZED"));
    }

    @Test
    void theFrontendCanReadTheRefusal() throws Exception {
        for (int i = 0; i < LIMIT; i++) {
            call(get(STATS), IP);
        }

        call(get(STATS).header(HttpHeaders.ORIGIN, "http://localhost:3000"), IP)
                .andExpect(error(429, "TOO_MANY_REQUESTS"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, HttpHeaders.RETRY_AFTER));
    }

    private static MockHttpServletRequestBuilder as(String token) {
        return get(STATS).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String ip) throws Exception {
        return mockMvc.perform(request.with(raw -> {
            raw.setRemoteAddr(ip);
            return raw;
        }));
    }
}
