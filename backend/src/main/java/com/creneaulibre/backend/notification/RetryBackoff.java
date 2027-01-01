package com.creneaulibre.backend.notification;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.function.DoubleSupplier;

/**
 * When to try again: exponential, with a bounded jitter so that the messages of a same cancellation do not all come back
 * at once.
 */
class RetryBackoff {

    private final RetryProperties retry;
    private final DoubleSupplier random;

    /** @param random from 0 (inclusive) to 1 (exclusive) */
    RetryBackoff(RetryProperties retry, DoubleSupplier random) {
        this.retry = retry;
        this.random = random;
    }

    /**
     * @param attempts already made
     * @param retryAfter header of the provider; null without any. It can only lengthen the delay
     * @param deadline the message is useless from then on
     * @return empty if there must not be any other attempt
     */
    Optional<Instant> nextAttempt(int attempts, String retryAfter, Instant now, Instant deadline) {
        if (attempts >= retry.maxAttempts()) {
            return Optional.empty();
        }
        Duration delay = jittered(exponential(attempts));
        Duration asked = parse(retryAfter, now);
        Instant next = ceilToSecond(now.plus(asked.compareTo(delay) > 0 ? asked : delay));
        return next.isBefore(deadline) ? Optional.of(next) : Optional.empty();
    }

    private Duration exponential(int attempts) {
        Duration delay = retry.initialDelay();
        for (int i = 1; i < attempts && delay.compareTo(retry.maxDelay()) < 0; i++) {
            delay = delay.multipliedBy(2);
        }
        return min(delay, retry.maxDelay());
    }

    private Duration jittered(Duration delay) {
        double factor = 1 + retry.jitterFactor() * (2 * random.getAsDouble() - 1);
        return Duration.ofMillis(Math.round(delay.toMillis() * factor));
    }

    /** Seconds or HTTP date (RFC 9110), between 0 and the longest delay accepted; 0 if it cannot be read. */
    private Duration parse(String retryAfter, Instant now) {
        String value = retryAfter == null ? "" : retryAfter.strip();
        if (value.matches("[0-9]+")) {
            // Too long for a number of seconds: the longest delay anyway.
            return value.length() > 9
                    ? retry.maxRetryAfter() : min(Duration.ofSeconds(Long.parseLong(value)), retry.maxRetryAfter());
        }
        try {
            Duration delay = Duration.between(
                    now, ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant());
            return delay.isNegative() ? Duration.ZERO : min(delay, retry.maxRetryAfter());
        } catch (DateTimeParseException e) {
            return Duration.ZERO;
        }
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    /** The precision of the columns. Not rounded down, which would come before the end of a Retry-After. */
    private static Instant ceilToSecond(Instant instant) {
        Instant floor = instant.truncatedTo(ChronoUnit.SECONDS);
        return floor.equals(instant) ? floor : floor.plusSeconds(1);
    }
}
