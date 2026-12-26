package com.creneaulibre.backend.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Billing without any Stripe variable: the default of the test profile. */
class BillingNotConfiguredApiTest extends ApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theSummaryStaysAvailable() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");

        getAs(clinic.token(), clinic.path("/billing")).andExpect(status().isOk())
                .andExpect(jsonPath("$.stripeConfigured").value(false));
    }

    @Test
    void checkoutAndPortalAreUnavailable() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");

        postAs(clinic.token(), clinic.path("/billing/checkout"), "{\"plan\": \"SOLO\"}")
                .andExpect(error(503, "BILLING_NOT_CONFIGURED"));
        postAs(clinic.token(), clinic.path("/billing/checkout"), "{\"plan\": \"TRIAL\"}")
                .andExpect(error(400, "VALIDATION_ERROR"));
        // Takes precedence over the missing customer.
        postAs(clinic.token(), clinic.path("/billing/portal"), null)
                .andExpect(error(503, "BILLING_NOT_CONFIGURED"));
        jdbc.update("UPDATE clinics SET stripe_customer_id = 'cus_1'");
        postAs(clinic.token(), clinic.path("/billing/portal"), null)
                .andExpect(error(503, "BILLING_NOT_CONFIGURED"));
    }

    /** Same answer as with Stripe configured. */
    @Test
    void aDemoClinicIsRefusedWhateverTheConfiguration() throws Exception {
        Session demo = demo();

        postAs(demo.token(), demo.path("/billing/checkout"), "{\"plan\": \"SOLO\"}")
                .andExpect(error(403, "FORBIDDEN")).andExpect(jsonPath("$.message").value(DEMO_BILLING_MESSAGE));
        postAs(demo.token(), demo.path("/billing/portal"), null)
                .andExpect(error(403, "FORBIDDEN")).andExpect(jsonPath("$.message").value(DEMO_BILLING_MESSAGE));
    }

    @Test
    void theWebhookIsUnavailable() throws Exception {
        mockMvc.perform(post("/api/webhooks/stripe").content("{}").header("Stripe-Signature", "t=1,v1=00"))
                .andExpect(error(503, "BILLING_NOT_CONFIGURED"));
        mockMvc.perform(post("/api/webhooks/stripe")).andExpect(error(503, "BILLING_NOT_CONFIGURED"));
    }
}
