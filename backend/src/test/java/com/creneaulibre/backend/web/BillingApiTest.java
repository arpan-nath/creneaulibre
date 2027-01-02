package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistStatus;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;

/** Billing summary, Checkout and Portal with Stripe configured (contract v1.4, section 9). */
@ExtendWith(OutputCaptureExtension.class)
class BillingApiTest extends StripeApiTestSupport {

    @Test
    void describesTheTrialOfANewClinic() throws Exception {
        billing().andExpect(status().isOk()).andExpect(content().json("""
                {"plan": "TRIAL", "status": "TRIALING", "trialEndsAt": "2027-01-29T12:00:00Z",
                 "currentPeriodEnd": null, "stripeConfigured": true, "hasCustomer": false,
                 "activeWaitlistCount": 0, "filledSlotsThisMonth": 0,
                 "savedRevenueCentsThisMonth": 0, "adminAccount": false}
                """, JsonCompareMode.STRICT));
    }

    @Test
    void describesASubscription() throws Exception {
        setStripeIds("cus_1", "sub_1");
        setSubscription("SOLO", "PAST_DUE");
        jdbc.update("UPDATE clinics SET current_period_end = '2027-02-01 00:00:00'");

        billing().andExpect(jsonPath("$.plan").value("SOLO")).andExpect(jsonPath("$.status").value("PAST_DUE"))
                .andExpect(jsonPath("$.currentPeriodEnd").value("2027-02-01T00:00:00Z"))
                .andExpect(jsonPath("$.hasCustomer").value(true));
    }

    @Test
    void countsTheActiveEntriesOfTheClinic() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        postAs(other.token(), other.path("/waitlist"), entryBody(other.serviceId(), "Lise"));
        for (WaitlistStatus status : WaitlistStatus.values()) {
            long id = createdId(postAs(clinic.token(), clinic.path("/waitlist"),
                    entryBody(clinic.serviceId(), status.name())));
            jdbc.update("UPDATE waitlist_entries SET status = ? WHERE id = ?", status.name(), id);
        }

        billing().andExpect(jsonPath("$.activeWaitlistCount").value(2));
    }

    /** The current month is January 2027, in UTC. */
    @ParameterizedTest
    @CsvSource({
            "2026-12-31T23:59:59Z, 0",
            "2027-01-01T00:00:00Z, 1",
            "2027-01-31T23:59:59Z, 1",
            "2027-02-01T00:00:00Z, 0"})
    void countsTheSlotsClaimedDuringTheCurrentMonth(Instant claimedAt, int expected) throws Exception {
        setPrice(clinic, 12_500);
        claimedSlot(clinic, claimedAt);

        billing().andExpect(jsonPath("$.filledSlotsThisMonth").value(expected))
                .andExpect(jsonPath("$.savedRevenueCentsThisMonth").value(expected * 12_500));
    }

    @Test
    void countsOnlyTheClaimedSlotsOfTheClinic() throws Exception {
        claimedSlot(clinic, NOW);
        claimedSlot(clinic, NOW);
        claimedSlot(register("Clinique Laurier", "admin@laurier.ca"), NOW);
        data.offer(data.slotOf(clinic.clinicId(), clinic.serviceId(), SlotStatus.OPEN), "Paul",
                OfferStatus.PENDING, NOW.plusSeconds(60));

        billing().andExpect(jsonPath("$.filledSlotsThisMonth").value(2));
    }

    @Test
    void sumsThePricesOfTheFilledSlotsOfTheClinic() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");
        setPrice(clinic, 12_500);
        setPrice(other, 70_000);
        long free = createdId(postAs(clinic.token(), clinic.path("/services"),
                "{\"name\": \"Suivi\", \"durationMinutes\": 30}"));
        long whitening = createdId(postAs(clinic.token(), clinic.path("/services"),
                "{\"name\": \"Blanchiment\", \"durationMinutes\": 45, \"priceCents\": 18000}"));
        claimedSlot(clinic, NOW);
        claimedSlot(clinic, NOW);
        claimedSlot(new Session(clinic.token(), clinic.clinicId(), whitening), NOW);
        claimedSlot(new Session(clinic.token(), clinic.clinicId(), free), NOW);
        claimedSlot(other, NOW);

        billing().andExpect(jsonPath("$.filledSlotsThisMonth").value(4))
                .andExpect(jsonPath("$.savedRevenueCentsThisMonth").value(43_000));
    }

    @Test
    void aServiceWithoutPriceSavesNothing() throws Exception {
        claimedSlot(clinic, NOW);

        billing().andExpect(jsonPath("$.filledSlotsThisMonth").value(1))
                .andExpect(jsonPath("$.savedRevenueCentsThisMonth").value(0));
    }

    /** Neither the losing offers nor a second claimed offer, which only corrupt data could contain, count twice. */
    @Test
    void aSlotWithSeveralOffersIsSummedOnce() throws Exception {
        setPrice(clinic, 12_500);
        Slot slot = claimedSlot(clinic, NOW);
        claimedOffer(slot, NOW);
        data.offer(slot, "Paul", OfferStatus.SUPERSEDED, NOW);

        billing().andExpect(jsonPath("$.filledSlotsThisMonth").value(1))
                .andExpect(jsonPath("$.savedRevenueCentsThisMonth").value(12_500));
    }

    /** Both the slot and the offer must be CLAIMED, as for the number of slots. */
    @ParameterizedTest
    @CsvSource({
            "BOOKED, CLAIMED", "OPEN, CLAIMED", "EXPIRED, CLAIMED",
            "CLAIMED, PENDING", "CLAIMED, EXPIRED", "CLAIMED, SUPERSEDED"})
    void ignoresTheOtherStatuses(SlotStatus slotStatus, OfferStatus offerStatus) throws Exception {
        setPrice(clinic, 12_500);
        claimedSlot(clinic, NOW);
        jdbc.update("UPDATE slots SET status = ?", slotStatus.name());
        jdbc.update("UPDATE slot_offers SET status = ?", offerStatus.name());

        billing().andExpect(jsonPath("$.filledSlotsThisMonth").value(0))
                .andExpect(jsonPath("$.savedRevenueCentsThisMonth").value(0));
    }

    @Test
    void refusesAnotherClinicAndAnonymousCalls() throws Exception {
        Session other = register("Clinique Laurier", "admin@laurier.ca");

        getAs(clinic.token(), other.path("/billing")).andExpect(error(403, "FORBIDDEN"));
        postAs(clinic.token(), other.path("/billing/checkout"), "{\"plan\": \"SOLO\"}")
                .andExpect(error(403, "FORBIDDEN"));
        postAs(clinic.token(), other.path("/billing/portal"), null).andExpect(error(403, "FORBIDDEN"));
        getAs(null, clinic.path("/billing")).andExpect(error(401, "UNAUTHORIZED"));
        postAs(null, clinic.path("/billing/checkout"), "{\"plan\": \"SOLO\"}").andExpect(error(401, "UNAUTHORIZED"));
        postAs(null, clinic.path("/billing/portal"), null).andExpect(error(401, "UNAUTHORIZED"));
        assertThat(CALLS).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"SOLO, price_solo", "CLINIC, price_clinic"})
    void createsACheckoutSession(String plan, String price) throws Exception {
        checkout("{\"plan\": \"" + plan + "\"}").andExpect(status().isOk()).andExpect(content().json("""
                {"checkoutUrl": "https://checkout.stripe.com/c/pay/cs_1"}
                """, JsonCompareMode.STRICT));

        assertThat(CALLS).singleElement().satisfies(call -> {
            assertThat(call.method()).isEqualTo("POST");
            assertThat(call.path()).isEqualTo("/v1/checkout/sessions");
            assertThat(call.authorization()).isEqualTo("Bearer " + SECRET_KEY);
            assertThat(call.contentType()).startsWith("application/x-www-form-urlencoded");
            assertThat(call.form()).isEqualTo(expectedForm(plan, price, "customer_email", "admin@rosemont.ca"));
        });
    }

    @Test
    void reusesTheStripeCustomer() throws Exception {
        setStripeIds("cus_1", null);

        checkout("{\"plan\": \"SOLO\"}").andExpect(status().isOk());

        assertThat(CALLS).singleElement().satisfies(call ->
                assertThat(call.form()).isEqualTo(expectedForm("SOLO", PRICE_SOLO, "customer", "cus_1")));
    }

    /** A second checkout would create a second subscription, billed in addition to the first. */
    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "PAST_DUE"})
    void refusesACheckoutToAClinicAlreadySubscribed(String status) throws Exception {
        setStripeIds("cus_1", "sub_1");
        setSubscription("SOLO", status);

        checkout("{\"plan\": \"CLINIC\"}").andExpect(error(409, "SUBSCRIPTION_ALREADY_ACTIVE"));
        checkout("{\"plan\": \"TRIAL\"}").andExpect(error(400, "VALIDATION_ERROR"));

        assertThat(CALLS).isEmpty();
    }

    /** The trial is covered by {@link #createsACheckoutSession}. */
    @Test
    void aCanceledClinicCanSubscribeAgain() throws Exception {
        setStripeIds("cus_1", "sub_1");
        setSubscription("SOLO", "CANCELED");

        checkout("{\"plan\": \"CLINIC\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.checkoutUrl").value("https://checkout.stripe.com/c/pay/cs_1"));

        assertThat(CALLS).singleElement().satisfies(call ->
                assertThat(call.form()).isEqualTo(expectedForm("CLINIC", PRICE_CLINIC, "customer", "cus_1")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"plan\": null}", "{\"plan\": \"\"}", "{\"plan\": \"TRIAL\"}",
            "{\"plan\": \"solo\"}", "{\"plan\": \"GOLD\"}", "{\"plan\": 1}"})
    void refusesAnInvalidPlan(String body) throws Exception {
        checkout(body).andExpect(error(400, "VALIDATION_ERROR"));
        assertThat(CALLS).isEmpty();
    }

    @Test
    void createsAPortalSession() throws Exception {
        setStripeIds("cus_1", "sub_1");
        stripeBody = "{\"url\": \"https://billing.stripe.com/p/session/1\"}";

        portal().andExpect(status().isOk()).andExpect(content().json("""
                {"portalUrl": "https://billing.stripe.com/p/session/1"}
                """, JsonCompareMode.STRICT));

        assertThat(CALLS).singleElement().satisfies(call -> {
            assertThat(call.path()).isEqualTo("/v1/billing_portal/sessions");
            assertThat(call.authorization()).isEqualTo("Bearer " + SECRET_KEY);
            assertThat(call.form()).isEqualTo(Map.of(
                    "customer", "cus_1", "return_url", "http://localhost:3000/dashboard/billing"));
        });
    }

    @Test
    void thePortalRequiresACustomer() throws Exception {
        portal().andExpect(error(400, "BAD_REQUEST"));
        assertThat(CALLS).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "402 | {\"error\": {\"message\": \"refus pour admin@rosemont.ca\"}}",
            "500 | oups",
            "302 | {\"url\": \"https://ailleurs.example\"}",
            "200 | {}",
            "200 | pas du json"})
    void aStripeFailureIsABadGateway(int status, String body, CapturedOutput output) throws Exception {
        stripeStatus = status;
        stripeBody = body;

        checkout("{\"plan\": \"SOLO\"}").andExpect(error(502, "BILLING_PROVIDER_ERROR"));

        assertThat(output).contains("Stripe").doesNotContain(SECRET_KEY, "refus pour");
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.creneaulibre.backend.billing.BillingService billingService;

    @org.springframework.beans.factory.annotation.Autowired
    private com.creneaulibre.backend.config.ApplicationExit exit;

    @Test
    void aRefusedConnectionToStripeIsABadGateway(CapturedOutput output) throws Exception {
        setStripeIds("cus_1", null);
        int port = com.creneaulibre.backend.billing.StripeClientErrorsTest.closedPort();
        try (var ignored = com.creneaulibre.backend.billing.StripeClientErrorsTest.redirectToPort(billingService, port)) {
            checkout("{\"plan\": \"SOLO\"}").andExpect(error(502, "BILLING_PROVIDER_ERROR"));
            portal().andExpect(error(502, "BILLING_PROVIDER_ERROR"));
        }

        assertThat(CALLS).isEmpty();
        assertThat(output).contains("ConnectException").doesNotContain(SECRET_KEY);
        assertThat(((com.creneaulibre.backend.config.RecordingExit) exit).calls()).isEmpty();
    }

    /** A real server that accepts the connections and never answers: the configured short Stripe read timeout applies. */
    @Test
    void aTimeoutOfStripeIsABadGateway(CapturedOutput output) throws Exception {
        setStripeIds("cus_1", null);
        try (var server = com.creneaulibre.backend.billing.StripeClientErrorsTest.silentServer();
                var ignored = com.creneaulibre.backend.billing.StripeClientErrorsTest.redirectToPortWithConfiguredTimeout(
                        billingService, server.port(), "app.stripe.timeout=200ms");
                var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            long start = System.nanoTime();
            var checkout = executor.submit(() -> checkout("{\"plan\": \"SOLO\"}")
                    .andExpect(error(502, "BILLING_PROVIDER_ERROR")));
            var portal = executor.submit(() -> portal()
                    .andExpect(error(502, "BILLING_PROVIDER_ERROR")));
            checkout.get(40, java.util.concurrent.TimeUnit.SECONDS);
            portal.get(40, java.util.concurrent.TimeUnit.SECONDS);

            assertThat(server.accepted.get()).isEqualTo(2);
            assertThat(java.time.Duration.ofNanos(System.nanoTime() - start))
                    .isBetween(java.time.Duration.ofMillis(180), java.time.Duration.ofSeconds(10));
        }

        assertThat(output).contains("Stripe call /v1/checkout/sessions failed", "Stripe call /v1/billing_portal/sessions failed")
                .doesNotContain(SECRET_KEY);
        assertThat(((com.creneaulibre.backend.config.RecordingExit) exit).calls()).isEmpty();
    }

    /** Even with a Stripe customer, which a demo clinic never has: the refusal comes before any other check. */
    @Test
    void aDemoClinicHasNeitherCheckoutNorPortal() throws Exception {
        clinic = demo();
        setStripeIds("cus_1", "sub_1");
        setSubscription("SOLO", "ACTIVE");

        checkout("{\"plan\": \"SOLO\"}").andExpect(error(403, "FORBIDDEN"))
                .andExpect(jsonPath("$.message").value(DEMO_BILLING_MESSAGE));
        portal().andExpect(error(403, "FORBIDDEN")).andExpect(jsonPath("$.message").value(DEMO_BILLING_MESSAGE));

        assertThat(CALLS).isEmpty();
        billing().andExpect(status().isOk());
    }

    private void setPrice(Session session, int priceCents) {
        jdbc.update("UPDATE services SET price_cents = ? WHERE id = ?", priceCents, session.serviceId());
    }

    private Slot claimedSlot(Session session, Instant claimedAt) {
        Slot slot = data.slotOf(session.clinicId(), session.serviceId(), SlotStatus.CLAIMED);
        claimedOffer(slot, claimedAt);
        return slot;
    }

    private void claimedOffer(Slot slot, Instant claimedAt) {
        SlotOffer offer = data.offer(slot, "Marie", OfferStatus.CLAIMED, NOW);
        jdbc.update("UPDATE slot_offers SET claimed_at = ? WHERE id = ?",
                LocalDateTime.ofInstant(claimedAt, ZoneOffset.UTC), offer.getId());
    }

    private Map<String, String> expectedForm(String plan, String price, String customerKey, String customer) {
        String id = Long.toString(clinic.clinicId());
        return new TreeMap<>(Map.ofEntries(
                Map.entry("mode", "subscription"),
                Map.entry("line_items[0][price]", price),
                Map.entry("line_items[0][quantity]", "1"),
                Map.entry("client_reference_id", id),
                Map.entry("metadata[clinicId]", id),
                Map.entry("metadata[plan]", plan),
                Map.entry("subscription_data[metadata][clinicId]", id),
                Map.entry("subscription_data[metadata][plan]", plan),
                Map.entry("success_url", "http://localhost:3000/dashboard/billing?checkout=success"),
                Map.entry("cancel_url", "http://localhost:3000/dashboard/billing?checkout=cancel"),
                Map.entry(customerKey, customer)));
    }

    private ResultActions billing() throws Exception {
        return getAs(clinic.token(), clinic.path("/billing"));
    }

    private ResultActions checkout(String body) throws Exception {
        return postAs(clinic.token(), clinic.path("/billing/checkout"), body);
    }

    private ResultActions portal() throws Exception {
        return postAs(clinic.token(), clinic.path("/billing/portal"), null);
    }
}
