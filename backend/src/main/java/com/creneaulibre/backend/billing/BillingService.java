package com.creneaulibre.backend.billing;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.SubscriptionPlan;
import com.creneaulibre.backend.dto.BillingResponse;
import com.creneaulibre.backend.dto.CheckoutResponse;
import com.creneaulibre.backend.dto.PortalResponse;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.security.AdminAccounts;
import com.creneaulibre.backend.service.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

/** Subscription of a clinic: summary, and links to the pages hosted by Stripe. */
@Service
public class BillingService {

    private final ClinicRepository clinics;
    private final WaitlistEntryRepository entries;
    private final SlotOfferRepository offers;
    private final StripeProperties stripe;
    private final StripeClient client;
    private final Clock clock;
    private final AdminAccounts adminAccounts;
    private final String billingPageUrl;

    public BillingService(ClinicRepository clinics, WaitlistEntryRepository entries, SlotOfferRepository offers,
            StripeProperties stripe, StripeClient client, Clock clock, AdminAccounts adminAccounts,
            @Value("${app.public-base-url}") String publicBaseUrl) {
        this.clinics = clinics;
        this.entries = entries;
        this.offers = offers;
        this.stripe = stripe;
        this.client = client;
        this.clock = clock;
        this.adminAccounts = adminAccounts;
        this.billingPageUrl = publicBaseUrl.strip().replaceAll("/+$", "") + "/dashboard/billing";
    }

    /**
     * Filled slots are counted by the date of their claim, slot_offers.claimed_at, which never changes afterwards;
     * slots.updated_at would move with any later change to the slot. The month is the calendar month in UTC.
     */
    @Transactional(readOnly = true)
    public BillingResponse get(Long clinicId) {
        Clinic clinic = find(clinicId);
        YearMonth month = YearMonth.now(clock.withZone(ZoneOffset.UTC));
        Instant start = month.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant end = month.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        return new BillingResponse(
                clinic.getSubscriptionPlan(),
                clinic.getSubscriptionStatus(),
                clinic.getTrialEndsAt(),
                clinic.getCurrentPeriodEnd(),
                stripe.isComplete(),
                clinic.hasStripeCustomer(),
                entries.countActive(clinicId),
                offers.countSlotsClaimedBetween(clinicId, start, end),
                offers.sumPriceCentsOfSlotsClaimedBetween(clinicId, start, end),
                adminAccounts.isAdminAccount(clinic));
    }

    /**
     * Not transactional: no database connection is held during the call to Stripe. Nothing is stored either, the
     * subscription is recorded by {@link StripeWebhookService} once paid.
     *
     * <p>Errors, in order: 400 for an invalid plan (checked by the controller), 403 for a demo clinic, 503 if
     * Stripe is not completely configured, then 409 if the clinic is already subscribed. An admin account gets
     * 409 ADMIN_ACCOUNT right after the check of the demo clinics, whatever the configuration of Stripe.
     * SUBSCRIPTION_ALREADY_ACTIVE refers to the Portal, so it only makes sense once Stripe is known to be configured;
     * and every 409 comes before any call to Stripe.
     */
    public CheckoutResponse checkout(Long clinicId, SubscriptionPlan plan) {
        Clinic clinic = findBillable(clinicId);
        if (adminAccounts.isAdminAccount(clinic)) {
            throw new ApiException(HttpStatus.CONFLICT, "ADMIN_ACCOUNT",
                    "Ce compte administrateur est exempté d'abonnement : aucun abonnement n'est nécessaire.");
        }
        String priceId = stripe.priceIdOf(plan);
        if (!stripe.isComplete() || priceId.isEmpty()) {
            throw notConfigured();
        }
        // A second subscription would be billed in addition to the first. A canceled one can be replaced.
        if (clinic.hasRunningSubscription()) {
            throw new ApiException(HttpStatus.CONFLICT, "SUBSCRIPTION_ALREADY_ACTIVE",
                    "Un abonnement est déjà en cours : changez de forfait depuis le portail de facturation.");
        }
        String id = clinic.getId().toString();

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("mode", "subscription");
        form.add("line_items[0][price]", priceId);
        form.add("line_items[0][quantity]", "1");
        form.add("client_reference_id", id);
        form.add("metadata[clinicId]", id);
        form.add("metadata[plan]", plan.name());
        form.add("subscription_data[metadata][clinicId]", id);
        form.add("subscription_data[metadata][plan]", plan.name());
        form.add("success_url", billingPageUrl + "?checkout=success");
        form.add("cancel_url", billingPageUrl + "?checkout=cancel");
        if (clinic.hasStripeCustomer()) {
            form.add("customer", clinic.getStripeCustomerId());
        } else {
            form.add("customer_email", clinic.getContactEmail());
        }
        return new CheckoutResponse(client.createCheckoutSession(form));
    }

    public PortalResponse portal(Long clinicId) {
        Clinic clinic = findBillable(clinicId);
        if (!stripe.hasSecretKey()) {
            throw notConfigured();
        }
        if (!clinic.hasStripeCustomer()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_REQUEST",
                    "Aucun abonnement à gérer : choisissez d'abord un forfait.");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("customer", clinic.getStripeCustomerId());
        form.add("return_url", billingPageUrl);
        return new PortalResponse(client.createPortalSession(form));
    }

    static ApiException notConfigured() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "BILLING_NOT_CONFIGURED",
                "La facturation n'est pas configurée.");
    }

    /** Refuses a demo clinic, before looking at the configuration so that the answer does not depend on it. */
    private Clinic findBillable(Long clinicId) {
        Clinic clinic = find(clinicId);
        if (clinic.isDemo()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "La facturation Stripe n'est pas disponible sur un compte de démonstration. "
                            + "Créez un compte clinique pour activer un abonnement.");
        }
        return clinic;
    }

    private Clinic find(Long clinicId) {
        return clinics.findById(clinicId).orElseThrow(() -> ApiException.notFound("Clinique introuvable."));
    }
}
