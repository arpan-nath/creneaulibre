package com.creneaulibre.backend.billing;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.SubscriptionPlan;
import com.creneaulibre.backend.domain.SubscriptionStatus;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.service.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Applies Stripe events to the subscription of the clinic concerned.
 *
 * <p>Stripe may deliver an event several times, and in any order. Events set a state rather than change it, so
 * repeating one is harmless. Besides, three rules protect the current subscription from late events:
 * <ul>
 * <li>an event created before the last one applied to the clinic is ignored. Dates are in seconds, so events of the
 * same second are both applied. Only the events applied move this date: an ignored event says nothing about the current
 * subscription, and must not hide an earlier one still to come;
 * <li>an event about another subscription is ignored, unless the current one is over;
 * <li>a canceled subscription stays canceled, as it does in Stripe (subscribing again creates a new one).
 * </ul>
 */
@Service
public class StripeWebhookService {

    private static final Logger log = LoggerFactory.getLogger(StripeWebhookService.class);

    private final StripeProperties stripe;
    private final StripeSignatureVerifier signatures;
    private final ClinicRepository clinics;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;

    public StripeWebhookService(StripeProperties stripe, StripeSignatureVerifier signatures, ClinicRepository clinics,
            ObjectMapper json, PlatformTransactionManager transactionManager) {
        this.stripe = stripe;
        this.signatures = signatures;
        this.clinics = clinics;
        this.json = json;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /**
     * @param payload the raw body, never null
     * @param signature the Stripe-Signature header, or null
     * @throws ApiException 503 without a webhook secret, 400 if the signature is invalid or the body is not JSON
     */
    public void receive(byte[] payload, String signature) {
        if (stripe.webhookSecret().isEmpty()) {
            throw BillingService.notConfigured();
        }
        if (!signatures.isValid(payload, signature, stripe.webhookSecret())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SIGNATURE",
                    "Signature Stripe absente, invalide ou expirée.");
        }
        JsonNode event;
        try {
            event = json.readTree(payload);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "Événement Stripe illisible.");
        }
        JsonNode object = event.path("data").path("object");
        String type = event.path("type").asText();
        Long created = event.path("created").isIntegralNumber() ? event.path("created").longValue() : null;
        transaction.executeWithoutResult(status -> {
            switch (type) {
                case "checkout.session.completed" -> checkoutCompleted(object, created);
                case "customer.subscription.updated" -> subscriptionUpdated(object, created);
                case "customer.subscription.deleted" -> subscriptionEnded(object, created);
                case "invoice.payment_failed" -> paymentFailed(object, created);
                default -> log.debug("Stripe event ignored: {}", type);
            }
        });
    }

    private void checkoutCompleted(JsonNode session, Long created) {
        String subscriptionId = id(session.path("subscription"));
        Clinic clinic = lock(clinicId(session.path("client_reference_id"))
                .filter(clinics::existsById)
                .or(() -> clinicId(session.path("metadata").path("clinicId"))), created);
        if (clinic == null || subscriptionId == null) {
            return;
        }
        // Already linked: either a repeated event, or subscription events arrived first. They know better.
        if (subscriptionId.equals(clinic.getStripeSubscriptionId())) {
            return;
        }
        if (isAnotherSubscription(clinic, subscriptionId) && clinic.hasRunningSubscription()) {
            // Either an old event, or a second subscription really paid, to be canceled and refunded in Stripe.
            log.warn("Stripe checkout ignored: clinic {} has subscription {}, not replaced by {}",
                    clinic.getId(), clinic.getStripeSubscriptionId(), subscriptionId);
            return;
        }
        clinic.recordStripeEvent(created);
        clinic.linkStripe(id(session.path("customer")), subscriptionId);
        clinic.setCurrentPeriodEnd(null);
        plan(session.path("metadata").path("plan")).ifPresent(clinic::setSubscriptionPlan);
        clinic.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
    }

    private void subscriptionUpdated(JsonNode subscription, Long created) {
        String subscriptionId = id(subscription.path("id"));
        String customerId = id(subscription.path("customer"));
        SubscriptionStatus status = status(subscription.path("status").asText());
        if (subscriptionId == null || status == null) {
            return;
        }
        Clinic clinic = lock(bySubscriptionOrCustomer(subscriptionId, customerId)
                .or(() -> clinicId(subscription.path("metadata").path("clinicId"))), created);
        if (clinic == null) {
            return;
        }
        boolean canceled = clinic.getSubscriptionStatus() == SubscriptionStatus.CANCELED;
        if (isAnotherSubscription(clinic, subscriptionId)) {
            // Only a clinic whose subscription is over can move to another one.
            if (!canceled || status == SubscriptionStatus.CANCELED) {
                return;
            }
        } else if (canceled) {
            return;
        }
        clinic.recordStripeEvent(created);
        clinic.linkStripe(clinic.hasStripeCustomer() ? null : customerId, subscriptionId);
        clinic.setSubscriptionStatus(status);

        JsonNode item = subscription.path("items").path("data").path(0);
        // The price first: the metadata, written at checkout, keeps the old plan after a change in the Portal.
        planOfPrice(id(item.path("price")))
                .or(() -> plan(subscription.path("metadata").path("plan")))
                .ifPresent(clinic::setSubscriptionPlan);
        // On the subscription itself, or on its items since API version 2025-03-31.
        JsonNode periodEnd = subscription.path("current_period_end").isIntegralNumber()
                ? subscription.path("current_period_end") : item.path("current_period_end");
        if (periodEnd.isIntegralNumber()) {
            clinic.setCurrentPeriodEnd(Instant.ofEpochSecond(periodEnd.longValue()));
        }
    }

    private void subscriptionEnded(JsonNode subscription, Long created) {
        String subscriptionId = id(subscription.path("id"));
        Clinic clinic = lock(bySubscriptionOrCustomer(subscriptionId, id(subscription.path("customer"))), created);
        if (clinic != null && !isAnotherSubscription(clinic, subscriptionId)) {
            clinic.recordStripeEvent(created);
            clinic.setSubscriptionStatus(SubscriptionStatus.CANCELED);
        }
    }

    private void paymentFailed(JsonNode invoice, Long created) {
        // On the invoice itself, or under its parent since API version 2025-03-31.
        String direct = id(invoice.path("subscription"));
        String subscriptionId = direct != null ? direct
                : id(invoice.path("parent").path("subscription_details").path("subscription"));
        Clinic clinic = lock(bySubscriptionOrCustomer(subscriptionId, id(invoice.path("customer"))), created);
        if (clinic != null && !isAnotherSubscription(clinic, subscriptionId)
                && clinic.getSubscriptionStatus() != SubscriptionStatus.CANCELED) {
            clinic.recordStripeEvent(created);
            clinic.setSubscriptionStatus(SubscriptionStatus.PAST_DUE);
        }
    }

    private Optional<Long> bySubscriptionOrCustomer(String subscriptionId, String customerId) {
        return Optional.ofNullable(subscriptionId).flatMap(clinics::findIdByStripeSubscriptionId)
                .or(() -> Optional.ofNullable(customerId).flatMap(clinics::findIdByStripeCustomerId));
    }

    /**
     * The lock serializes the events of a clinic, which Stripe may deliver simultaneously.
     *
     * @return null if the event must be ignored: no matching clinic, or a more recent event already applied
     */
    private Clinic lock(Optional<Long> clinicId, Long created) {
        Clinic clinic = clinicId.flatMap(clinics::findByIdForUpdate).orElse(null);
        if (clinic == null) {
            log.warn("Stripe event ignored: no matching clinic");
        } else if (clinic.isOlderThanLastStripeEvent(created)) {
            log.info("Stripe event ignored: older than the last one applied to clinic {}", clinic.getId());
            return null;
        }
        return clinic;
    }

    private static boolean isAnotherSubscription(Clinic clinic, String subscriptionId) {
        return subscriptionId != null && clinic.getStripeSubscriptionId() != null
                && !clinic.getStripeSubscriptionId().equals(subscriptionId);
    }

    /** @return null for a status without equivalent, such as "incomplete" (first payment still pending) */
    private static SubscriptionStatus status(String stripeStatus) {
        return switch (stripeStatus) {
            case "active" -> SubscriptionStatus.ACTIVE;
            case "trialing" -> SubscriptionStatus.TRIALING;
            case "past_due", "unpaid" -> SubscriptionStatus.PAST_DUE;
            case "canceled", "incomplete_expired" -> SubscriptionStatus.CANCELED;
            default -> null;
        };
    }

    private static Optional<SubscriptionPlan> plan(JsonNode name) {
        return switch (name.asText()) {
            case "SOLO" -> Optional.of(SubscriptionPlan.SOLO);
            case "CLINIC" -> Optional.of(SubscriptionPlan.CLINIC);
            default -> Optional.empty();
        };
    }

    private Optional<SubscriptionPlan> planOfPrice(String priceId) {
        if (priceId == null) {
            return Optional.empty();
        }
        return priceId.equals(stripe.priceIdSolo()) ? Optional.of(SubscriptionPlan.SOLO)
                : priceId.equals(stripe.priceIdClinic()) ? Optional.of(SubscriptionPlan.CLINIC)
                : Optional.empty();
    }

    private static Optional<Long> clinicId(JsonNode value) {
        try {
            return Optional.of(Long.valueOf(value.asText()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** Stripe represents a related object by its id or, when expanded, by the object itself. */
    private static String id(JsonNode value) {
        String id = value.isObject() ? value.path("id").textValue() : value.textValue();
        return id == null || id.isBlank() ? null : id;
    }
}
