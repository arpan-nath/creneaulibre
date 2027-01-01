package com.creneaulibre.backend.notification;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Retries of the messages. The values are justified in docs/decisions.md. app.notification.retry.enabled and
 * .poll-interval are read by NotificationRetrySchedulingConfig.
 *
 * @param maxAttempts including the first one
 * @param jitterFactor 0.25: each delay varies by 25% at most, in both directions
 * @param claimLease time after which an attempt that never ended, because the application stopped, can be taken over;
 *     what it covers is explained in NotificationDispatcher
 * @param maxRetryAfter longest delay that a provider can impose with Retry-After
 */
@ConfigurationProperties("app.notification.retry")
record RetryProperties(
        @DefaultValue("5") int maxAttempts,
        @DefaultValue("30s") Duration initialDelay,
        @DefaultValue("5m") Duration maxDelay,
        @DefaultValue("0.25") double jitterFactor,
        @DefaultValue("60s") Duration claimLease,
        @DefaultValue("5m") Duration maxRetryAfter) {

    RetryProperties {
        require(maxAttempts >= 1, "max-attempts must be at least 1");
        require(initialDelay.isPositive(), "initial-delay must be positive");
        require(maxDelay.compareTo(initialDelay) >= 0, "max-delay must not be below initial-delay");
        require(jitterFactor >= 0 && jitterFactor < 1, "jitter-factor must be at least 0 and below 1");
        // The columns have a precision of one second.
        require(claimLease.compareTo(Duration.ofSeconds(1)) >= 0, "claim-lease must be at least 1 second");
        require(!maxRetryAfter.isNegative(), "max-retry-after must not be negative");
    }

    private static void require(boolean valid, String problem) {
        if (!valid) {
            throw new IllegalArgumentException("app.notification.retry." + problem);
        }
    }
}
