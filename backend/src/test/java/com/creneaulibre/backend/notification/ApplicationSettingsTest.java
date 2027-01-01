package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.consent.ContactOptOuts;
import com.zaxxer.hikari.HikariConfig;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.io.ClassPathResource;

/**
 * The real application.yml, as in production: without the test profile, which hides its values in the other tests, nor the
 * environment variables of the host. What a STOP or a claim waits for must fit within the timeouts around it.
 */
class ApplicationSettingsTest {

    /** Of Twilio for its webhook, and of the frontend (TIMEOUT_MS in frontend/src/lib/api.ts). */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    /** innodb_lock_wait_timeout, by default: a STOP that waits longer for a call would fail. */
    private static final Duration LOCK_WAIT_TIMEOUT = Duration.ofSeconds(50);

    private final Binder settings = settings();

    private static Binder settings() {
        try {
            MutablePropertySources sources = new MutablePropertySources();
            new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"))
                    .forEach(sources::addLast);
            assertThat(sources).as("a single document, without any profile").hasSize(1);
            return new Binder(ConfigurationPropertySources.from(sources),
                    new PropertySourcesPlaceholdersResolver(sources), ApplicationConversionService.getSharedInstance());
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aCallToAProviderEndsBeforeEverythingThatWaitsForIt() {
        NotificationProperties notifications =
                settings.bind("app.notifications", NotificationProperties.class).get();
        Duration call = notifications.connectTimeout().plus(notifications.readTimeout());

        assertThat(call).isPositive().isLessThan(REQUEST_TIMEOUT).isLessThan(LOCK_WAIT_TIMEOUT)
                .isLessThan(settings.bind("app.notification.retry", RetryProperties.class).get().claimLease());
    }

    /** One connection for each sending thread, which keeps it during its call, and 10 for the requests. */
    @Test
    void theSendingsLeaveTenConnectionsToTheRequests() {
        HikariConfig pool = settings.bind("spring.datasource.hikari", HikariConfig.class).get();

        assertThat(pool.getMaximumPoolSize()).isEqualTo(10 + NotificationConfig.MAX_POOL_SIZE);
    }

    /** The last attempt of a STOP starts at the end of the window, then waits for a connection, twice after a conflict. */
    @Test
    void aStopWithoutAConnectionGivesUpBeforeTwilioDoes() {
        HikariConfig pool = settings.bind("spring.datasource.hikari", HikariConfig.class).get();
        Duration connection = Duration.ofMillis(pool.getConnectionTimeout());

        assertThat(ContactOptOuts.CONNECTION_RETRY_WINDOW).as("leaves time for another attempt").isGreaterThan(connection);
        assertThat(ContactOptOuts.CONNECTION_RETRY_WINDOW.plus(connection.multipliedBy(2))).isLessThan(REQUEST_TIMEOUT);
    }
}
