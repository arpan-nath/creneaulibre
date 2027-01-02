package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.SubscriptionPlan;
import com.creneaulibre.backend.domain.SubscriptionStatus;
import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.domain.UserRole;
import java.time.Instant;

public record MeResponse(
        Long clinicId,
        String clinicSlug,
        String clinicName,
        String email,
        UserRole role,
        SubscriptionPlan subscriptionPlan,
        SubscriptionStatus subscriptionStatus,
        Instant trialEndsAt,
        String address,
        String phone,
        boolean adminAccount) {

    public static MeResponse from(User user, boolean adminAccount) {
        Clinic clinic = user.getClinic();
        return new MeResponse(clinic.getId(), clinic.getSlug(), clinic.getName(), user.getEmail(), user.getRole(),
                clinic.getSubscriptionPlan(), clinic.getSubscriptionStatus(), clinic.getTrialEndsAt(),
                clinic.getAddress(), clinic.getPhone(), adminAccount);
    }
}
