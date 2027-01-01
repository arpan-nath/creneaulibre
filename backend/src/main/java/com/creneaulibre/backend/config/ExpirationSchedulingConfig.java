package com.creneaulibre.backend.config;

import com.creneaulibre.backend.service.OfferExpirationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Sans cette configuration (app.expiration.enabled=false), le service reste appelable directement. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.expiration.enabled", matchIfMissing = true)
class ExpirationSchedulingConfig {

    private final OfferExpirationService expiration;

    ExpirationSchedulingConfig(OfferExpirationService expiration) {
        this.expiration = expiration;
    }

    /** An exception is logged by ScheduledTaskErrorConfig, and does not prevent the next run; an Error shuts the application down. */
    @Scheduled(fixedDelayString = "${app.expiration.interval}")
    void expireDue() {
        expiration.expireDue();
    }
}
