package com.creneaulibre.backend.config;

import com.creneaulibre.backend.service.DemoClinicCleanupService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Enables scheduling by itself, so that it does not depend on app.expiration.enabled. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.demo-cleanup.enabled", matchIfMissing = true)
class DemoCleanupSchedulingConfig {

    private final DemoClinicCleanupService cleanup;

    DemoCleanupSchedulingConfig(DemoClinicCleanupService cleanup) {
        this.cleanup = cleanup;
    }

    @Scheduled(fixedDelayString = "${app.demo-cleanup.interval}")
    void purgeExpired() {
        cleanup.purgeExpired();
    }
}
