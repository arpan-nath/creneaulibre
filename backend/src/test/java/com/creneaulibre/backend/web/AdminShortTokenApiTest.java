package com.creneaulibre.backend.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** An ADMIN_STATS_TOKEN of 31 characters is ignored; AdminStatsApiTest uses one of 32 characters. */
@TestPropertySource(properties = {
        "app.admin.stats-token=" + AdminShortTokenApiTest.TOKEN, "spring.datasource.hikari.maximum-pool-size=4"})
class AdminShortTokenApiTest extends ApiTestSupport {

    static final String TOKEN = "short-token-of-31-characters-ab";

    @Test
    void evenTheMatchingHeaderIsRefused() throws Exception {
        mockMvc.perform(get("/api/admin/stats").header("X-Admin-Token", TOKEN)).andExpect(error(404, "NOT_FOUND"));
    }
}
