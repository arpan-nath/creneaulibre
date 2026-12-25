package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.billing.StripeSignatures;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;

/** POST /api/webhooks/stripe, signed as Stripe does (contract v1.4, section 9). */
@ExtendWith(OutputCaptureExtension.class)
class StripeWebhookApiTest extends StripeApiTestSupport {

    private static final String WEBHOOK = "/api/webhooks/stripe";
    /** 2027-02-15T12:00:00Z. */
    private static final long PERIOD_END = 1_802_692_800L;

    // Signature

    @Test
    void refusesAMissingBadOrExpiredSignature(CapturedOutput output) throws Exception {
        byte[] payload = checkoutCompleted("sub_1", "SOLO").getBytes(StandardCharsets.UTF_8);
        long now = NOW.getEpochSecond();

        mockMvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(error(400, "INVALID_SIGNATURE"));
        for (String header : new String[] {"", "abc", "t=" + now,
                StripeSignatures.header("whsec_autre", now, payload),
                StripeSignatures.header(WEBHOOK_SECRET, now - 301, payload),
                StripeSignatures.header(WEBHOOK_SECRET, now + 301, payload),
                StripeSignatures.header(WEBHOOK_SECRET, now, "{}".getBytes(StandardCharsets.UTF_8))}) {
            mockMvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(payload)
                    .header("Stripe-Signature", header)).andExpect(error(400, "INVALID_SIGNATURE"));
        }
        mockMvc.perform(post(WEBHOOK)).andExpect(error(400, "INVALID_SIGNATURE"));

        assertClinic("TRIAL", "TRIALING", null, null, null);
        assertThat(output).doesNotContain(WEBHOOK_SECRET);
    }

    @Test
    void acceptsAnyContentTypeAndIgnoresAStaleToken() throws Exception {
        byte[] payload = "{\"type\": \"inconnu\"}".getBytes(StandardCharsets.UTF_8);

        mockMvc.perform(post(WEBHOOK).contentType(MediaType.TEXT_PLAIN).content(payload)
                        .header("Authorization", "Bearer perime")
                        .header("Stripe-Signature",
                                StripeSignatures.header(WEBHOOK_SECRET, NOW.getEpochSecond() - 300, payload)))
                .andExpect(status().isOk());
    }

    @Test
    void refusesASignedBodyThatIsNotAnEvent() throws Exception {
        send("pas du json").andExpect(error(400, "BAD_REQUEST"));
    }

    // checkout.session.completed

    @ParameterizedTest
    @ValueSource(strings = {"SOLO", "CLINIC"})
    void aCompletedCheckoutActivatesTheSubscription(String plan) throws Exception {
        deliverTwice(checkoutCompleted("sub_1", plan));

        assertClinic(plan, "ACTIVE", "cus_1", "sub_1", null);
    }

    @Test
    void aCompletedCheckoutCanBeLocatedByItsMetadata() throws Exception {
        received("""
                {"type": "checkout.session.completed", "data": {"object": {"mode": "subscription",
                  "customer": "cus_1", "subscription": "sub_1",
                  "metadata": {"clinicId": "%d", "plan": "SOLO"}}}}
                """.formatted(clinic.clinicId()));

        assertClinic("SOLO", "ACTIVE", "cus_1", "sub_1", null);
    }

    /** Stripe may redeliver the event for days: it must not undo what happened to the subscription since. */
    @Test
    void aRedeliveredCheckoutDoesNotReviveACanceledSubscription() throws Exception {
        received(checkoutCompleted("sub_1", "SOLO"));
        received(subscriptionDeleted("sub_1", "cus_1"));

        received(checkoutCompleted("sub_1", "SOLO"));

        assertClinic("SOLO", "CANCELED", "cus_1", "sub_1", null);
    }

    @Test
    void aClinicCanSubscribeAgainAfterACancellation() throws Exception {
        setStripeIds("cus_1", "sub_1");
        setSubscription("SOLO", "CANCELED");
        jdbc.update("UPDATE clinics SET current_period_end = '2027-01-01 00:00:00'");

        received(checkoutCompleted("sub_2", "CLINIC"));

        assertClinic("CLINIC", "ACTIVE", "cus_1", "sub_2", null);
    }

    // customer.subscription.updated

    @ParameterizedTest
    @CsvSource({
            "active,             ACTIVE",
            "trialing,           TRIALING",
            "past_due,           PAST_DUE",
            "unpaid,             PAST_DUE",
            "canceled,           CANCELED",
            "incomplete_expired, CANCELED",
            // Not mapped by the contract: the clinic is left as is.
            "incomplete,         ACTIVE",
            "paused,             ACTIVE"})
    void anUpdateMapsTheStripeStatus(String stripeStatus, String expected) throws Exception {
        setStripeIds("cus_1", "sub_1");
        setSubscription("SOLO", "ACTIVE");

        deliverTwice(subscriptionUpdated("sub_1", "cus_1", stripeStatus, "SOLO", PRICE_SOLO));

        assertThat(clinicRow()).containsEntry("subscription_status", expected);
    }

    @Test
    void anUpdateSetsThePlanAndThePeriod() throws Exception {
        setStripeIds("cus_1", "sub_1");
        setSubscription("SOLO", "PAST_DUE");

        received(subscriptionUpdated("sub_1", "cus_1", "active", "CLINIC", PRICE_CLINIC));

        assertClinic("CLINIC", "ACTIVE", "cus_1", "sub_1", "2027-02-15 12:00:00");
    }

    /** A plan changed in the Billing Portal changes the price, but not the metadata written at checkout. */
    @ParameterizedTest
    @CsvSource({
            "SOLO,   price_clinic,  CLINIC",
            "CLINIC, price_inconnu, CLINIC",
            "GOLD,   price_inconnu, SOLO"})
    void thePriceDeterminesThePlanThenTheMetadata(String metadataPlan, String price, String expected)
            throws Exception {
        setStripeIds("cus_1", "sub_1");
        setSubscription("SOLO", "ACTIVE");

        received(subscriptionUpdated("sub_1", "cus_1", "active", metadataPlan, price));

        assertThat(clinicRow()).containsEntry("subscription_plan", expected);
    }

    /** API versions from 2025-03-31 onwards carry the period on the subscription items. */
    @Test
    void readsThePeriodFromTheItemsToo() throws Exception {
        setStripeIds("cus_1", "sub_1");

        received("""
                {"type": "customer.subscription.updated", "data": {"object": {"id": "sub_1", "customer": "cus_1",
                  "status": "active",
                  "items": {"data": [{"price": {"id": "price_solo"}, "current_period_end": %d}]}}}}
                """.formatted(PERIOD_END));

        assertClinic("SOLO", "ACTIVE", "cus_1", "sub_1", "2027-02-15 12:00:00");
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {"null, null", "cus_1, null"})
    void anUpdateFillsInMissingIdentifiers(String customerId, String subscriptionId) throws Exception {
        setStripeIds(customerId, subscriptionId);

        received(subscriptionUpdated("sub_1", "cus_1", "active", "SOLO", PRICE_SOLO));

        assertClinic("SOLO", "ACTIVE", "cus_1", "sub_1", "2027-02-15 12:00:00");
        // The checkout event may arrive last.
        received(checkoutCompleted("sub_1", "SOLO"));
        assertClinic("SOLO", "ACTIVE", "cus_1", "sub_1", "2027-02-15 12:00:00");
    }

    /** Stripe does not guarantee the order of events, but a canceled subscription is never reactivated. */
    @Test
    void aLateUpdateDoesNotReviveACanceledSubscription() throws Exception {
        setStripeIds("cus_1", "sub_1");
        received(subscriptionDeleted("sub_1", "cus_1"));

        received(subscriptionUpdated("sub_1", "cus_1", "active", "SOLO", PRICE_SOLO));
        received(paymentFailed("sub_1", "cus_1"));

        assertThat(clinicRow()).containsEntry("subscription_status", "CANCELED");
    }

    // customer.subscription.deleted and invoice.payment_failed

    @ParameterizedTest
    @ValueSource(strings = {"sub_1", ""})
    void aDeletedSubscriptionIsCanceled(String knownSubscription) throws Exception {
        setStripeIds("cus_1", knownSubscription.isEmpty() ? null : knownSubscription);
        setSubscription("SOLO", "ACTIVE");

        deliverTwice(subscriptionDeleted("sub_1", "cus_1"));

        assertThat(clinicRow()).containsEntry("subscription_status", "CANCELED")
                .containsEntry("subscription_plan", "SOLO");
    }

    @ParameterizedTest
    @ValueSource(strings = {"sub_1", ""})
    void aFailedPaymentIsPastDue(String knownSubscription) throws Exception {
        setStripeIds("cus_1", knownSubscription.isEmpty() ? null : knownSubscription);
        setSubscription("CLINIC", "ACTIVE");

        deliverTwice(paymentFailed("sub_1", "cus_1"));

        assertThat(clinicRow()).containsEntry("subscription_status", "PAST_DUE")
                .containsEntry("subscription_plan", "CLINIC");
    }

    /** API versions from 2025-03-31 onwards moved the subscription of an invoice under "parent". */
    @Test
    void readsTheSubscriptionFromTheInvoiceParentToo() throws Exception {
        setStripeIds(null, "sub_1");
        setSubscription("SOLO", "ACTIVE");

        received("""
                {"type": "invoice.payment_failed", "data": {"object": {"customer": "cus_9",
                  "parent": {"subscription_details": {"subscription": "sub_1"}}}}}
                """);

        assertThat(clinicRow()).containsEntry("subscription_status", "PAST_DUE");
    }

    /** The customer matches, but the clinic has since moved to another subscription. */
    @Test
    void eventsAboutAFormerSubscriptionAreIgnored() throws Exception {
        setStripeIds("cus_1", "sub_2");
        setSubscription("CLINIC", "ACTIVE");

        received(subscriptionDeleted("sub_1", "cus_1"));
        received(paymentFailed("sub_1", "cus_1"));
        received(subscriptionUpdated("sub_1", "cus_1", "canceled", "SOLO", PRICE_SOLO));

        assertClinic("CLINIC", "ACTIVE", "cus_1", "sub_2", null);
    }

    // Ignored events

    @Test
    void ignoresUnknownEventsAndUnknownClinics() throws Exception {
        setStripeIds("cus_1", "sub_1");

        received("{\"type\": \"customer.created\", \"data\": {\"object\": {\"customer\": \"cus_1\"}}}");
        received("{}");
        received("[]");
        received("{\"type\": \"checkout.session.completed\"}");
        received("{\"type\": \"customer.subscription.updated\", \"data\": {\"object\": {}}}");
        received("{\"type\": \"customer.subscription.deleted\", \"data\": {\"object\": {}}}");
        received("{\"type\": \"invoice.payment_failed\", \"data\": {\"object\": {}}}");
        received(checkoutCompleted("sub_9", "SOLO").replace("\"" + clinic.clinicId() + "\"", "\"999999\""));
        received(checkoutCompleted("sub_9", "SOLO").replace("\"" + clinic.clinicId() + "\"", "\"abc\""));
        received(subscriptionDeleted("sub_9", "cus_9"));
        received(paymentFailed("sub_9", "cus_9"));

        assertClinic("TRIAL", "TRIALING", "cus_1", "sub_1", null);
    }

    @Test
    void changesOnlyTheClinicConcerned() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        received(checkoutCompleted("sub_1", "SOLO"));

        assertThat(jdbc.queryForObject("SELECT subscription_status FROM clinics WHERE id = ?", String.class,
                other.clinicId())).isEqualTo("TRIALING");
    }

    private String checkoutCompleted(String subscriptionId, String plan) {
        return """
                {"id": "evt_1", "type": "checkout.session.completed", "data": {"object": {
                  "id": "cs_1", "mode": "subscription", "client_reference_id": "%1$d",
                  "customer": "cus_1", "subscription": "%2$s",
                  "metadata": {"clinicId": "%1$d", "plan": "%3$s"}}}}
                """.formatted(clinic.clinicId(), subscriptionId, plan);
    }

    private String subscriptionUpdated(String id, String customer, String status, String plan, String price) {
        return """
                {"id": "evt_2", "type": "customer.subscription.updated", "data": {"object": {
                  "id": "%s", "customer": "%s", "status": "%s", "current_period_end": %d,
                  "metadata": {"clinicId": "%d", "plan": "%s"},
                  "items": {"data": [{"price": {"id": "%s"}}]}}}}
                """.formatted(id, customer, status, PERIOD_END, clinic.clinicId(), plan, price);
    }

    private static String subscriptionDeleted(String id, String customer) {
        return """
                {"id": "evt_3", "type": "customer.subscription.deleted", "data": {"object": {
                  "id": "%s", "customer": "%s", "status": "canceled"}}}
                """.formatted(id, customer);
    }

    private static String paymentFailed(String subscription, String customer) {
        return """
                {"id": "evt_4", "type": "invoice.payment_failed", "data": {"object": {
                  "id": "in_1", "subscription": "%s", "customer": "%s"}}}
                """.formatted(subscription, customer);
    }

    private void deliverTwice(String event) throws Exception {
        received(event);
        Map<String, Object> once = clinicRow();
        received(event);
        assertThat(clinicRow()).isEqualTo(once);
    }

    private void received(String event) throws Exception {
        send(event).andExpect(status().isOk())
                .andExpect(content().json("{\"received\": true}", JsonCompareMode.STRICT));
    }

    private ResultActions send(String event) throws Exception {
        byte[] payload = event.getBytes(StandardCharsets.UTF_8);
        return mockMvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(payload)
                .header("Stripe-Signature", StripeSignatures.header(WEBHOOK_SECRET, NOW.getEpochSecond(), payload)));
    }

    private void assertClinic(String plan, String status, String customer, String subscription, String periodEnd) {
        Map<String, Object> row = clinicRow();
        assertThat(row).containsEntry("subscription_plan", plan).containsEntry("subscription_status", status)
                .containsEntry("stripe_customer_id", customer).containsEntry("stripe_subscription_id", subscription)
                .containsEntry("period_end", periodEnd);
    }

    private Map<String, Object> clinicRow() {
        return jdbc.queryForMap("""
                SELECT subscription_plan, subscription_status, stripe_customer_id, stripe_subscription_id,
                       CAST(current_period_end AS CHAR(19)) AS period_end
                FROM clinics WHERE id = ?
                """, clinic.clinicId());
    }
}
