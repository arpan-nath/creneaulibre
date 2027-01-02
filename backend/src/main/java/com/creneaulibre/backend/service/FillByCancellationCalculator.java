package com.creneaulibre.backend.service;

import com.creneaulibre.backend.dto.AdminStatsResponse.FillByCancellation;
import com.creneaulibre.backend.dto.AdminStatsResponse.FillByHour;
import com.creneaulibre.backend.dto.AdminStatsResponse.FillByLeadTime;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Cancelled slots, filled or not, by the hour of the cancellation in the time zone of the clinic, and by the time
 * between the cancellation and the start of the appointment. The time zone is applied here, never by the database.
 */
public final class FillByCancellationCalculator {

    static final ZoneId DEFAULT_ZONE = ZoneId.of("America/Toronto");
    static final List<String> BUCKETS = List.of("LT_2H", "H2_6", "H6_24", "GE_24H");

    private static final Duration TWO_HOURS = Duration.ofHours(2);
    private static final Duration SIX_HOURS = Duration.ofHours(6);
    private static final Duration ONE_DAY = Duration.ofHours(24);

    private FillByCancellationCalculator() {
    }

    /**
     * @param timezone time zone of the clinic; Toronto when it is missing or unknown
     * @param hasOffer at least one waitlist offer was created for the slot, whatever its status
     */
    public record Cancellation(Instant cancelledAt, Instant startsAt, boolean filled, String timezone,
            boolean hasOffer) {
        public Cancellation(Instant cancelledAt, Instant startsAt, boolean filled, String timezone) {
            this(cancelledAt, startsAt, filled, timezone, false);
        }
    }

    /** A cancellation at or after the start of the appointment is left out: it could not be filled any more. */
    public static FillByCancellation compute(String window, List<Cancellation> cancellations) {
        long[] hourCancelled = new long[24];
        long[] hourFilled = new long[24];
        long[] bucketCancelled = new long[BUCKETS.size()];
        long[] bucketFilled = new long[BUCKETS.size()];
        long[] bucketEligible = new long[BUCKETS.size()];
        long[] bucketEligibleFilled = new long[BUCKETS.size()];
        for (Cancellation cancellation : cancellations) {
            Duration lead = Duration.between(cancellation.cancelledAt(), cancellation.startsAt());
            if (lead.isZero() || lead.isNegative()) {
                continue;
            }
            int hour = cancellation.cancelledAt().atZone(zoneOf(cancellation.timezone())).getHour();
            int bucket = bucketOf(lead);
            hourCancelled[hour]++;
            bucketCancelled[bucket]++;
            if (cancellation.hasOffer()) {
                bucketEligible[bucket]++;
                if (cancellation.filled()) {
                    bucketEligibleFilled[bucket]++;
                }
            }
            if (cancellation.filled()) {
                hourFilled[hour]++;
                bucketFilled[bucket]++;
            }
        }
        List<FillByHour> byHour = new ArrayList<>();
        for (int hour = 0; hour < 24; hour++) {
            byHour.add(new FillByHour(hour, hourCancelled[hour], hourFilled[hour],
                    rate(hourFilled[hour], hourCancelled[hour])));
        }
        List<FillByLeadTime> byLeadTime = new ArrayList<>();
        for (int bucket = 0; bucket < BUCKETS.size(); bucket++) {
            byLeadTime.add(new FillByLeadTime(BUCKETS.get(bucket), bucketCancelled[bucket], bucketFilled[bucket],
                    rate(bucketFilled[bucket], bucketCancelled[bucket]), bucketEligible[bucket]));
        }
        long total = 0;
        long filled = 0;
        long aheadCancelled = 0;
        long aheadFilled = 0;
        long eligible = 0;
        long eligibleFilled = 0;
        for (int bucket = 0; bucket < BUCKETS.size(); bucket++) {
            total += bucketCancelled[bucket];
            filled += bucketFilled[bucket];
            if (bucket > 0) {
                aheadCancelled += bucketCancelled[bucket];
                aheadFilled += bucketFilled[bucket];
                eligible += bucketEligible[bucket];
                eligibleFilled += bucketEligibleFilled[bucket];
            }
        }
        return new FillByCancellation(window, total, filled, total - filled, rate(filled, total), byHour, byLeadTime,
                rate(aheadFilled, aheadCancelled), eligible, rate(eligibleFilled, eligible));
    }

    /** Lower bound included, upper bound excluded: exactly 2 h is H2_6, 6 h is H6_24, 24 h is GE_24H. */
    static int bucketOf(Duration lead) {
        if (lead.compareTo(TWO_HOURS) < 0) {
            return 0;
        }
        if (lead.compareTo(SIX_HOURS) < 0) {
            return 1;
        }
        if (lead.compareTo(ONE_DAY) < 0) {
            return 2;
        }
        return 3;
    }

    static ZoneId zoneOf(String timezone) {
        if (timezone == null || timezone.isBlank()) {
            return DEFAULT_ZONE;
        }
        try {
            return ZoneId.of(timezone.trim());
        } catch (RuntimeException e) {
            return DEFAULT_ZONE;
        }
    }

    /** Percentage with one decimal, as the SMS latency; null when nothing is counted. */
    static Double rate(long filled, long cancelled) {
        return cancelled == 0 ? null : Math.round((filled * 1000.0) / cancelled) / 10.0;
    }
}
