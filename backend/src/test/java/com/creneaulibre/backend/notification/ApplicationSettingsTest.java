package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.creneaulibre.backend.consent.OptOutDeadline;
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

    /**
     * The last attempt of a STOP starts early enough to wait for a connection as long as the pool lets it. Then, at worst,
     * the pool checks that the connection is alive, and the INSERT has one more second (OptOutDeadlineTest,
     * StopUnderSaturationTest). The default of HikariCP for that check, 5 seconds, would exceed what Twilio accepts.
     */
    @Test
    void aStopWithoutAConnectionGivesUpBeforeTwilioDoes() {
        HikariConfig pool = settings.bind("spring.datasource.hikari", HikariConfig.class).get();
        Duration connection = Duration.ofMillis(pool.getConnectionTimeout());

        assertThat(connection).isLessThanOrEqualTo(OptOutDeadline.CONNECTION_WAIT);
        assertThat(OptOutDeadline.TOTAL.minus(OptOutDeadline.CONNECTION_WAIT)).as("leaves time for other attempts")
                .isGreaterThan(connection.multipliedBy(2));
        Duration validation = Duration.ofMillis(pool.getValidationTimeout());
        assertThat(validation).isEqualTo(Duration.ofSeconds(1)).isLessThan(connection);
        assertThat(OptOutDeadline.TOTAL).isEqualTo(Duration.ofSeconds(11));
        assertThat(OptOutDeadline.TOTAL.plus(validation).plusSeconds(1)).as("documented worst case")
                .isEqualTo(Duration.ofSeconds(13)).isLessThan(REQUEST_TIMEOUT);
    }

    /** Long after a busy contact or the lease of an instance that stopped, neither of which is worth an alert. */
    @Test
    void anOptOutThatIsNotAppliedIsReportedAfterFiveMinutes() {
        OptOutInboxProperties inbox = settings.bind("app.opt-out-inbox", OptOutInboxProperties.class).get();

        assertThat(inbox.alertAfter()).isEqualTo(Duration.ofMinutes(5)).isGreaterThan(inbox.claimLease());
        assertThatThrownBy(() -> new OptOutInboxProperties(inbox.claimLease(), inbox.retention(), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("app.opt-out-inbox.alert-after");
    }

    /** What became of a message is written again once at least, and never at the end of its lease. */
    @Test
    void aResultIsWrittenAgainWithinTheLease() {
        Duration connection = Duration.ofMillis(
                settings.bind("spring.datasource.hikari", HikariConfig.class).get().getConnectionTimeout());
        NotificationProperties notifications =
                settings.bind("app.notifications", NotificationProperties.class).get();

        assertThat(NotificationDispatcher.WRITE_RETRY_WINDOW).isGreaterThan(connection.multipliedBy(2));
        assertThat(NotificationDispatcher.LEASE_MARGIN).isGreaterThan(connection);
        assertThat(notifications.connectTimeout().plus(notifications.readTimeout())
                .plus(NotificationDispatcher.WRITE_RETRY_WINDOW).plus(NotificationDispatcher.LEASE_MARGIN))
                .isLessThan(settings.bind("app.notification.retry", RetryProperties.class).get().claimLease());
    }
}
