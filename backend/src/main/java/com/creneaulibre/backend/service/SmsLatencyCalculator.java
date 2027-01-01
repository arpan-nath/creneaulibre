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
 * <p>Target: at least 95% of delivered SMS under 30 seconds ({@code <= 30_000 ms}) from outbox creation to
 * {@code delivered_at}. Splits total latency into queue time ({@code created_at -> provider_accepted_at}) and
 * carrier time ({@code provider_accepted_at -> delivered_at}).
 */
public final class SmsLatencyCalculator {

    public static final long TARGET_UNDER_MS = 30_000L;

    public record Sample(Instant createdAt, Instant providerAcceptedAt, Instant deliveredAt) {
    }

    private SmsLatencyCalculator() {
    }

    public static SmsLatency compute(String window, List<Sample> samples) {
        if (samples == null || samples.isEmpty()) {
            return new SmsLatency(window, 0, null, null, null, null, null, null, null);
        }
        List<Long> totals = new ArrayList<>(samples.size());
        List<Long> queues = new ArrayList<>(samples.size());
        List<Long> carriers = new ArrayList<>(samples.size());
        long under30s = 0;

        for (Sample sample : samples) {
            if (sample.createdAt() == null || sample.deliveredAt() == null) {
                continue;
            }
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

        if (totals.isEmpty()) {
            return new SmsLatency(window, 0, null, null, null, null, null, null, null);
        }

        Collections.sort(totals);
        Collections.sort(queues);
        Collections.sort(carriers);

        long count = totals.size();
        double under30sPct = Math.round((under30s * 1000.0) / count) / 10.0;

        return new SmsLatency(
                window,
                count,
                nearestRank(totals, 50),
                nearestRank(totals, 95),
                under30sPct,
                queues.isEmpty() ? null : nearestRank(queues, 50),
                queues.isEmpty() ? null : nearestRank(queues, 95),
                carriers.isEmpty() ? null : nearestRank(carriers, 50),
                carriers.isEmpty() ? null : nearestRank(carriers, 95));
    }

    /** Nearest-rank percentile on an already-sorted non-empty list. */
    static long nearestRank(List<Long> sorted, int percentile) {
        int index = (int) Math.ceil((percentile / 100.0) * sorted.size()) - 1;
        index = Math.max(0, Math.min(index, sorted.size() - 1));
        return sorted.get(index);
    }
}
