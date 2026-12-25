package com.creneaulibre.backend.billing;

import com.creneaulibre.backend.domain.SubscriptionPlan;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Stripe settings, all optional. A missing value and an empty value are equivalent: "". */
@ConfigurationProperties("app.stripe")
public record StripeProperties(
        String secretKey, String webhookSecret, String priceIdSolo, String priceIdClinic, String apiBaseUrl) {

    public StripeProperties {
        secretKey = clean(secretKey);
        webhookSecret = clean(webhookSecret);
        priceIdSolo = clean(priceIdSolo);
        priceIdClinic = clean(priceIdClinic);
        apiBaseUrl = clean(apiBaseUrl).replaceAll("/+$", "");
        if (apiBaseUrl.isEmpty()) {
            apiBaseUrl = "https://api.stripe.com";
        }
    }

    /**
     * Whether every plan can be sold, and the subscriptions recorded: without the webhook secret, a clinic would pay
     * and never be activated.
     */
    boolean isComplete() {
        return hasSecretKey() && !webhookSecret.isEmpty() && !priceIdSolo.isEmpty() && !priceIdClinic.isEmpty();
    }

    boolean hasSecretKey() {
        return !secretKey.isEmpty();
    }

    /** @return "" if the plan is not sold or not configured */
    String priceIdOf(SubscriptionPlan plan) {
        return switch (plan) {
            case TRIAL -> "";
            case SOLO -> priceIdSolo;
            case CLINIC -> priceIdClinic;
        };
    }

    /** Do not log the secrets. */
    @Override
    public String toString() {
        return "StripeProperties[]";
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }
}
