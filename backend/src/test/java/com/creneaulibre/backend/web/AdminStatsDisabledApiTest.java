package com.creneaulibre.backend.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Default configuration: neither ADMIN_EMAILS nor ADMIN_STATS_TOKEN is set, so nobody is an administrator. */
class AdminStatsDisabledApiTest extends ApiTestSupport {

    private static final String STATS = "/api/admin/stats";

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "null", "any-token"})
    void noTokenIsAccepted(String token) throws Exception {
        mockMvc.perform(get(STATS).header("X-Admin-Token", token)).andExpect(error(404, "NOT_FOUND"));
    }

    @Test
    void noUserIsAccepted() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");

        getAs(owner.token(), STATS).andExpect(error(404, "NOT_FOUND"));
        getAs(null, STATS).andExpect(error(404, "NOT_FOUND"));
    }
}
