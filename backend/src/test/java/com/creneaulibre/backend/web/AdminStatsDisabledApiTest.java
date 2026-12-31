package com.creneaulibre.backend.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;

/** Default configuration: neither ADMIN_EMAILS nor ADMIN_STATS_TOKEN is set, so nobody is an administrator. */
class AdminStatsDisabledApiTest extends ApiTestSupport {

    private static final String STATS = "/api/admin/stats";

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "null", "any-token"})
    void noTokenIsAccepted(String token) throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");

        mockMvc.perform(get(STATS).header("X-Admin-Token", token))
                .andExpect(error(404, "NOT_FOUND"))
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE));
        mockMvc.perform(get(STATS).header("X-Admin-Token", token)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + owner.token()))
                .andExpect(error(404, "NOT_FOUND"))
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE));
    }

    @Test
    void noUserIsAccepted() throws Exception {
        Session owner = register("Clinique Rosemont", "admin@rosemont.ca");
        Session staff = addStaff(owner, "staff@rosemont.ca");

        getAs(owner.token(), STATS).andExpect(error(404, "NOT_FOUND"));
        getAs(staff.token(), STATS).andExpect(error(404, "NOT_FOUND"));
    }

    @Test
    void aSessionIsStillRequired() throws Exception {
        for (String token : new String[] {null, "not-a-jwt"}) {
            getAs(token, STATS).andExpect(error(401, "UNAUTHORIZED"))
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        }
    }
}
