package com.creneaulibre.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.dto.AdminStatsResponse.SmsLatency;
import com.creneaulibre.backend.service.SmsLatencyCalculator.Sample;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Fixed-dataset verification of nearest-rank SMS latency percentiles and queue/carrier split. */
class SmsLatencyCalculatorTest {

    @Test
    void emptyDatasetReturnsZeroCountAndNullMetrics() {
        SmsLatency result = SmsLatencyCalculator.compute("7d", List.of());
        assertThat(result.window()).isEqualTo("7d");
        assertThat(result.count()).isZero();
        assertThat(result.p50Ms()).isNull();
        assertThat(result.p95Ms()).isNull();
        assertThat(result.under30sPct()).isNull();
        assertThat(result.queueP50Ms()).isNull();
        assertThat(result.queueP95Ms()).isNull();
        assertThat(result.carrierP50Ms()).isNull();
        assertThat(result.carrierP95Ms()).isNull();
    }

    @Test
    void computesDeterministicNearestRankPercentilesOnFixedDataset() {
        // 20 samples with known total, queue, and carrier latencies:
        // sample i (1..20): queue = i * 100 ms, carrier = i * 1000 ms, total = i * 1100 ms.
        // Sorted totals (ms): 1100, 2200, ..., 11000 (10th), ..., 20900 (19th), 22000 (20th)
        // Wait: let's include 1 sample over 30s (sample 20 = 35000 ms: queue 2000 ms + carrier 33000 ms)
        // so 19/20 = 95.0% are under 30s!
        Instant base = Instant.parse("2027-01-15T12:00:00Z");
        List<Sample> samples = new ArrayList<>();
        for (int i = 1; i <= 19; i++) {
            Instant created = base.plusSeconds(i);
            Instant accepted = created.plusMillis(i * 100L);
            Instant delivered = accepted.plusMillis(i * 1_000L);
            samples.add(new Sample(true, created, accepted, delivered));
        }
        // 20th sample: 35,000 ms total (2,000 ms queue + 33,000 ms carrier) -> over 30s
        Instant c20 = base.plusSeconds(20);
        samples.add(new Sample(true, c20, c20.plusMillis(2_000L), c20.plusMillis(35_000L)));

        // Shuffle order (reverse) to verify sorting is applied before nearest-rank selection.
        List<Sample> reversed = samples.reversed();

        SmsLatency result = SmsLatencyCalculator.compute("30d", reversed);

        // n = 20: p50 -> ceil(10.0) = 10th element (i=10); p95 -> ceil(19.0) = 19th element (i=19).
        assertThat(result.window()).isEqualTo("30d");
        assertThat(result.count()).isEqualTo(20);
        assertThat(result.p50Ms()).isEqualTo(11_000L);
        assertThat(result.p95Ms()).isEqualTo(20_900L);
        assertThat(result.under30sPct()).isEqualTo(95.0);
        assertThat(result.queueP50Ms()).isEqualTo(1_000L);
        assertThat(result.queueP95Ms()).isEqualTo(1_900L);
        assertThat(result.carrierP50Ms()).isEqualTo(10_000L);
        assertThat(result.carrierP95Ms()).isEqualTo(19_000L);
    }

    @Test
    void boundaryAtExactly30SecondsCountsAsUnder30s() {
        Instant base = Instant.parse("2027-01-15T12:00:00Z");
        List<Sample> samples = List.of(
                new Sample(true, base, base.plusMillis(1_000), base.plusMillis(30_000)),
                new Sample(true, base, base.plusMillis(1_000), base.plusMillis(30_001)));

        SmsLatency result = SmsLatencyCalculator.compute("7d", samples);

        assertThat(result.count()).isEqualTo(2);
        assertThat(result.under30sPct()).isEqualTo(50.0);
        assertThat(result.p50Ms()).isEqualTo(30_000L);
        assertThat(result.p95Ms()).isEqualTo(30_001L);
    }
}
