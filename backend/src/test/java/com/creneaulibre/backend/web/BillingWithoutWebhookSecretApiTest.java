package com.creneaulibre.backend.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Without the webhook secret, a clinic would pay but its subscription could never be recorded: nothing is sold. */
@TestPropertySource(properties = {
        "app.stripe.secret-key=sk_test_secret",
        "app.stripe.price-id-solo=price_solo",
        "app.stripe.price-id-clinic=price_clinic"})
class BillingWithoutWebhookSecretApiTest extends ApiTestSupport {

    @Test
    void nothingIsSoldWithoutTheWebhookSecret() throws Exception {
        Session clinic = register("Clinique Rosemont", "admin@rosemont.ca");

        getAs(clinic.token(), clinic.path("/billing")).andExpect(status().isOk())
                .andExpect(jsonPath("$.stripeConfigured").value(false));
        for (String plan : new String[] {"SOLO", "CLINIC"}) {
            postAs(clinic.token(), clinic.path("/billing/checkout"), "{\"plan\": \"" + plan + "\"}")
                    .andExpect(error(503, "BILLING_NOT_CONFIGURED"));
        }
        mockMvc.perform(post("/api/webhooks/stripe").content("{}").header("Stripe-Signature", "t=1,v1=00"))
                .andExpect(error(503, "BILLING_NOT_CONFIGURED"));
    }
}
