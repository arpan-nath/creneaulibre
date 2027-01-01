package com.creneaulibre.backend.notification;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The opt-outs received and not applied yet. The values are justified in docs/decisions.md. app.opt-out-inbox.enabled,
 * .poll-interval and .purge-interval are read by OptOutInboxSchedulingConfig.
 *
 * @param claimLease time after which a request being applied by an instance that stopped is taken over; also the pause
 *     after an unexpected failure
 * @param retention of a request that was applied, if it could not be deleted at once
 */
@ConfigurationProperties("app.opt-out-inbox")
record OptOutInboxProperties(
        @DefaultValue("30s") Duration claimLease,
        @DefaultValue("24h") Duration retention) {

    OptOutInboxProperties {
        if (!claimLease.isPositive()) {
            throw new IllegalArgumentException("app.opt-out-inbox.claim-lease must be positive");
        }
        if (retention.isNegative()) {
            throw new IllegalArgumentException("app.opt-out-inbox.retention must not be negative");
        }
    }
}
