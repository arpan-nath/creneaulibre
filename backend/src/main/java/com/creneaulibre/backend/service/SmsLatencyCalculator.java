package com.creneaulibre.backend.service;

import com.creneaulibre.backend.dto.AdminStatsResponse.SmsLatency;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Deterministic SMS delivery latency aggregator using nearest-rank percentiles:
 * for a sorted list of {@code n} values and percentile {@code p} in {@code (0, 100]},
 * the index is {@code ceil((p / 100.0) * n) - 1} (0-based).
 *
 * <p>The percentiles are those of the delivered SMS, from outbox creation to {@code delivered_at}, to the millisecond.
 * {@code under30sPct} is the share of the SMS with a final status (delivered, undelivered or failed, failures of the
 * sending included) that were delivered in 30 seconds or less; {@code failedPct} the share that failed. Target: at least
 * 95% under 30 seconds. Splits total latency into queue time ({@code created_at -> provider_accepted_at}) and carrier
 * time ({@code provider_accepted_at -> delivered_at}).
 */
public final class SmsLatencyCalculator {

    public static final long TARGET_UNDER_MS = 30_000L;

    /**
     * @param delivered true if the SMS was delivered; false if it failed (undelivered, failed, or never accepted)
     */
    public record Sample(boolean delivered, Instant createdAt, Instant providerAcceptedAt, Instant deliveredAt) {
    }

    private SmsLatencyCalculator() {
    }

    public static SmsLatency compute(String window, List<Sample> samples) {
        List<Long> totals = new ArrayList<>();
        List<Long> queues = new ArrayList<>();
        List<Long> carriers = new ArrayList<>();
        long under30s = 0;
        long failed = 0;
        long finals = 0;

        for (Sample sample : samples == null ? List.<Sample>of() : samples) {
            if (!sample.delivered()) {
                finals++;
                failed++;
                continue;
            }
            if (sample.createdAt() == null || sample.deliveredAt() == null) {
                continue;
            }
            finals++;
            long totalMs = Math.max(0L, Duration.between(sample.createdAt(), sample.deliveredAt()).toMillis());
            totals.add(totalMs);
            if (totalMs <= TARGET_UNDER_MS) {
                under30s++;
            }
            if (sample.providerAcceptedAt() != null) {
                queues.add(Math.max(0L, Duration.between(sample.createdAt(), sample.providerAcceptedAt()).toMillis()));
                carriers.add(Math.max(0L,
                        Duration.between(sample.providerAcceptedAt(), sample.deliveredAt()).toMillis()));
            }
        }

        if (finals == 0) {
            return new SmsLatency(window, 0, null, null, null, null, null, null, null, null, 0);
        }

        Collections.sort(totals);
        Collections.sort(queues);
        Collections.sort(carriers);

        return new SmsLatency(
                window,
                totals.size(),
                totals.isEmpty() ? null : nearestRank(totals, 50),
                totals.isEmpty() ? null : nearestRank(totals, 95),
                percent(under30s, finals),
                queues.isEmpty() ? null : nearestRank(queues, 50),
                queues.isEmpty() ? null : nearestRank(queues, 95),
                carriers.isEmpty() ? null : nearestRank(carriers, 50),
                carriers.isEmpty() ? null : nearestRank(carriers, 95),
                percent(failed, finals),
                0);
    }

    private static double percent(long part, long total) {
        return Math.round((part * 1000.0) / total) / 10.0;
    }

    /** Nearest-rank percentile on an already-sorted non-empty list. */
    static long nearestRank(List<Long> sorted, int percentile) {
        int index = (int) Math.ceil((percentile / 100.0) * sorted.size()) - 1;
        index = Math.max(0, Math.min(index, sorted.size() - 1));
        return sorted.get(index);
    }
}
