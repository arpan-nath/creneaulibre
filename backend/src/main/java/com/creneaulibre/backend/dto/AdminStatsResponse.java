package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.Clinic;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Usage statistics. Must never contain any personal data of the patients nor of the users.
 *
 * @param realClinics clinics without any administrator among their users, the most recently active first
 * @param internalClinics clinics with at least one administrator, in the same order
 */
public record AdminStatsResponse(
        Instant generatedAt,
        Totals totals,
        DemoSessions demoSessions,
        List<ClinicStats> realClinics,
        List<ClinicStats> internalClinics) {

    /** @param activeDemoClinics demo clinics not deleted yet */
    public record Totals(int realClinics, int internalClinics, long activeDemoClinics) {
    }

    /** @param daily the last 30 days in America/Toronto, today being the last one; none is missing */
    public record DemoSessions(long last7Days, long last30Days, List<DailySessions> daily) {
    }

    public record DailySessions(LocalDate date, int sessions) {
    }

    public record ClinicStats(
            Long id,
            String name,
            String slug,
            Instant createdAt,
            String plan,
            String subscriptionStatus,
            long users,
            long services,
            long slots,
            long waitlistEntries,
            long offersSent,
            long offersClaimed,
            Instant lastActivityAt) {

        public static ClinicStats of(Clinic clinic, long users, long services, long slots, long waitlistEntries,
                long offersSent, long offersClaimed, Instant lastActivityAt) {
            return new ClinicStats(
                    clinic.getId(),
                    clinic.getName(),
                    clinic.getSlug(),
                    clinic.getCreatedAt(),
                    clinic.getSubscriptionPlan() == null ? null : clinic.getSubscriptionPlan().name(),
                    clinic.getSubscriptionStatus() == null ? null : clinic.getSubscriptionStatus().name(),
                    users, services, slots, waitlistEntries, offersSent, offersClaimed, lastActivityAt);
        }
    }
}
