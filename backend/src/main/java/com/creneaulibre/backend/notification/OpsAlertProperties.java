package com.creneaulibre.backend.notification;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param window each instance of the application sends at most one alert per window to each administrator, for all the
 *     failures meanwhile
 */
@ConfigurationProperties("app.ops-alert")
record OpsAlertProperties(@DefaultValue("false") boolean emailEnabled, @DefaultValue("15m") Duration window) {

    OpsAlertProperties {
        if (!window.isPositive()) {
            throw new IllegalArgumentException("app.ops-alert.window must be positive");
        }
    }
}
