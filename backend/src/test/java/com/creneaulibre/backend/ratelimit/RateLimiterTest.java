package com.creneaulibre.backend.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

    private static final class MutableClock extends Clock {

        private volatile Instant now = Instant.parse("2027-01-15T12:00:00Z");

        void advanceMillis(long millis) {
            now = now.plusMillis(millis);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    }

    private final MutableClock clock = new MutableClock();
    private final RateLimiter limiter = new RateLimiter(clock);

    @Test
    void theWindowSlides() {
        assertThat(acquire("a")).isZero();
        clock.advanceMillis(40_000);
        assertThat(acquire("a")).isZero();
        assertThat(acquire("a")).isEqualTo(20);

        // Rounded up: retrying after the announced delay must succeed.
        clock.advanceMillis(19_500);
        assertThat(acquire("a")).isEqualTo(1);
        clock.advanceMillis(500);
        assertThat(acquire("a")).isZero();
        // Only the oldest request left the window: the one made at 40 s still counts.
        assertThat(acquire("a")).isEqualTo(40);
    }

    @Test
    void addressesAndRulesAreIndependent() {
        assertThat(acquire("a")).isZero();
        assertThat(acquire("a")).isZero();
        assertThat(acquire("a")).isPositive();

        assertThat(acquire("b")).isZero();
        assertThat(limiter.tryAcquire("autre", "a", 2)).isZero();
    }

    @Test
    void forgetsIdleAddresses() {
        for (int i = 0; i < 1000; i++) {
            acquire("ip-" + i);
        }
        assertThat(limiter.trackedKeys()).isEqualTo(1000);

        clock.advanceMillis(60_000);
        acquire("a");

        assertThat(limiter.trackedKeys()).isEqualTo(1);
    }

    @Test
    void neverExceedsTheLimitUnderConcurrency() throws Exception {
        AtomicInteger accepted = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            for (int i = 0; i < 400; i++) {
                pool.execute(() -> {
                    if (limiter.tryAcquire("regle", "a", 50) == 0) {
                        accepted.incrementAndGet();
                    }
                });
            }
        } finally {
            pool.shutdown();
        }
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

        assertThat(accepted).hasValue(50);
    }

    private long acquire(String address) {
        return limiter.tryAcquire("regle", address, 2);
    }
}
