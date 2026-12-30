package com.creneaulibre.backend.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.creneaulibre.backend.ratelimit.RateLimiter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** The limit follows the ADMIN_RATE_LIMIT_PER_MINUTE variable. */
@TestPropertySource(properties = {
        "app.rate-limit.enabled=true", "ADMIN_RATE_LIMIT_PER_MINUTE=2",
        "spring.datasource.hikari.maximum-pool-size=4"})
class AdminRateLimitSettingTest extends ApiTestSupport {

    @Autowired
    private RateLimiter limiter;

    @BeforeEach
    @AfterEach
    void reset() {
        limiter.reset();
    }

    @Test
    void appliesTheConfiguredLimit() throws Exception {
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(get("/api/admin/stats")).andExpect(error(401, "UNAUTHORIZED"));
        }
        mockMvc.perform(get("/api/admin/stats")).andExpect(error(429, "TOO_MANY_REQUESTS"));
    }
}
