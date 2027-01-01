package com.creneaulibre.backend.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * Sliding window limiter: at most N accepted requests per rule and client during any one-minute period.
 *
 * <p>Kept in memory, so each instance of the application counts separately and a restart resets the counters.
 */
@Component
public class RateLimiter {

    private static final long WINDOW_MILLIS = Duration.ofMinutes(1).toMillis();

    private record Key(String rule, String client) {
    }

    private final Clock clock;
    /** Times of the accepted requests, oldest first. A deque is only accessed inside compute(), which locks its key. */
    private final ConcurrentMap<Key, Deque<Long>> accepted = new ConcurrentHashMap<>();
    private final AtomicLong lastCleanup;

    public RateLimiter(Clock clock) {
        this.clock = clock;
        this.lastCleanup = new AtomicLong(clock.millis());
    }

    /**
     * @param client short identifier of what the requests are counted by, such as an address
     * @return 0 if the request is accepted, otherwise the number of seconds (at least 1) to wait before retrying
     */
    public long tryAcquire(String rule, String client, int limit) {
        long now = clock.millis();
        forgetIdleClients(now);
        long[] waitMillis = {0};
        accepted.compute(new Key(rule, client), (key, existing) -> {
            Deque<Long> times = existing == null ? new ArrayDeque<>() : existing;
            while (!times.isEmpty() && isOutsideWindow(times.peekFirst(), now)) {
                times.removeFirst();
            }
            if (times.size() < limit) {
                times.addLast(now);
            } else {
                waitMillis[0] = times.peekFirst() + WINDOW_MILLIS - now;
            }
            return times;
        });
        return Math.ceilDiv(waitMillis[0], 1000L);
    }

    /** @param retryAfter in seconds, from {@link #tryAcquire} */
    public static String refusalMessage(long retryAfter) {
        return "Trop de requêtes. Veuillez réessayer dans " + retryAfter + " s.";
    }

    /** Forgets all requests; meant for tests. */
    public void reset() {
        accepted.clear();
    }

    int trackedKeys() {
        return accepted.size();
    }

    /** At most once per window, so that memory stays bounded by the traffic of the last two minutes. */
    private void forgetIdleClients(long now) {
        long last = lastCleanup.get();
        if (isOutsideWindow(last, now) && lastCleanup.compareAndSet(last, now)) {
            accepted.keySet().forEach(key -> accepted.computeIfPresent(key, (k, times) ->
                    isOutsideWindow(times.peekLast(), now) ? null : times));
        }
    }

    private static boolean isOutsideWindow(long time, long now) {
        return now - time >= WINDOW_MILLIS;
    }
}
