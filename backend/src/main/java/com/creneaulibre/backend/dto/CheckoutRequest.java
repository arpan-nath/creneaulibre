package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.SubscriptionPlan;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** The plan is a string so that an unknown one is a VALIDATION_ERROR rather than unreadable JSON. */
public record CheckoutRequest(
        @NotNull(message = PLAN_REQUIRED)
        @Pattern(regexp = "SOLO|CLINIC", message = PLAN_REQUIRED)
        String plan) {

    private static final String PLAN_REQUIRED = "le forfait doit être SOLO ou CLINIC";

    public SubscriptionPlan subscriptionPlan() {
        return SubscriptionPlan.valueOf(plan);
    }
}
