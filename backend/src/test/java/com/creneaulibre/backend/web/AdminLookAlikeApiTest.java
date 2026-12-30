package com.creneaulibre.backend.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;

/** The registration accepts all these look-alikes of an admin email: none may give access to the statistics. */
@TestPropertySource(properties = {
        "app.admin.emails=boss@creneaulibre.example,andr\u00E9@creneaulibre.example",
        "app.admin.stats-token=" + AdminLookAlikeApiTest.TOKEN,
        "spring.datasource.hikari.maximum-pool-size=4"})
class AdminLookAlikeApiTest extends ApiTestSupport {

    static final String TOKEN = "look-alike-test-token-0123456789";

    private static final String STATS = "/api/admin/stats";

    @ParameterizedTest
    @ValueSource(strings = {
            // Cyrillic "o", then Cyrillic "e".
            "b\u043Ess@creneaulibre.example", "boss@cr\u0435neaulibre.example",
            // Dotless "i", and dotted capital "I", whose lower case is "i" and a combining dot.
            "boss@creneaul\u0131bre.example", "BOSS@CRENEAUL\u0130BRE.EXAMPLE",
            // Zero-width space, joiner and no-break space.
            "bo\u200Bss@creneaulibre.example", "boss\u200D@creneaulibre.example", "\uFEFFboss@creneaulibre.example",
            // Full-width "b", equal to "b" in NFKC only.
            "\uFF42oss@creneaulibre.example",
            // Decomposed accent (NFD), and no accent at all.
            "andre\u0301@creneaulibre.example", "andre@creneaulibre.example"})
    void aLookAlikeIsAnOrdinaryUser(String email) throws Exception {
        Session session = register("Look Alike", email);

        getAs(session.token(), STATS).andExpect(error(404, "NOT_FOUND"));
        mockMvc.perform(get(STATS).header("X-Admin-Token", TOKEN)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.internalClinics").value(0))
                .andExpect(jsonPath("$.totals.realClinics").value(1));
    }

    @Test
    void theExactEmailIsAnAdministrator() throws Exception {
        getAs(register("Exact", "ANDR\u00C9@CRENEAULIBRE.example").token(), STATS).andExpect(status().isOk());
    }
}
