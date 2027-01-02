package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.SubscriptionPlan;
import com.creneaulibre.backend.domain.SubscriptionStatus;
import java.time.Instant;

public record BillingResponse(
        SubscriptionPlan plan,
        SubscriptionStatus status,
        Instant trialEndsAt,
        Instant currentPeriodEnd,
        boolean stripeConfigured,
        boolean hasCustomer,
        long activeWaitlistCount,
        long filledSlotsThisMonth,
        long savedRevenueCentsThisMonth,
        boolean adminAccount) {
}
