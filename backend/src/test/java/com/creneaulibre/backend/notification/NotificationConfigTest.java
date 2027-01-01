package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.notification.NotificationProperties.Resend;
import com.creneaulibre.backend.notification.NotificationProperties.Twilio;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.ContextConsumer;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;

/** Choix de l'expéditeur selon le profil, l'URL et les fournisseurs, avec le vrai application.yml. */
@ExtendWith(OutputCaptureExtension.class)
class NotificationConfigTest {

    private static final String[] TWILIO = {
            "app.notifications.twilio.account-sid=ACsecretsid",
            "app.notifications.twilio.auth-token=secret-token",
            "app.notifications.twilio.from-number=+15005550006"};
    private static final String[] RESEND = {
            "app.notifications.resend.api-key=re_secret",
            "app.notifications.resend.from-email=offres@example.com"};
    private static final String[] SECRETS = {
            "ACsecretsid", "secret-token", "+15005550006", "re_secret", "offres@example.com"};
    private static final String[] NO_PROVIDER = {
            "app.notifications.twilio.account-sid=", "app.notifications.twilio.auth-token=",
            "app.notifications.twilio.from-number=", "app.notifications.twilio.base-url=https://api.twilio.com",
            "app.notifications.resend.api-key=", "app.notifications.resend.from-email=",
            "app.notifications.resend.base-url=https://api.resend.com"};

    private final ApplicationContextRunner bare = new ApplicationContextRunner()
            .withInitializer(context -> context.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
            .withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
            .withUserConfiguration(NotificationConfig.class)
            .withBean(InboundOptOuts.class, () -> mock(InboundOptOuts.class))
            .withBean(OpsAlertService.class, () -> mock(OpsAlertService.class));

    private final ApplicationContextRunner application =
            bare.withInitializer(new ConfigDataApplicationContextInitializer());

    /** Un profil vide représente l'absence de profil actif. */
    @ParameterizedTest
    @CsvSource({"'',''", "'','  '", "prod,''", "prod,'  '", "staging,''"})
    void refusesToStartWithoutAUrlOutsideDevAndTest(String profiles, String url) {
        start(profiles, url, started -> assertRefused(started, "doit être définie"));
    }

    @Test
    void refusesToStartWhenThePropertyIsAbsent() {
        bare.withPropertyValues("spring.profiles.active=prod", "app.notifications.connect-timeout=2s",
                        "app.notifications.read-timeout=5s")
                .run(started -> assertRefused(started, "doit être définie"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "prod"})
    void refusesPlainHttpOutsideDevAndTest(String profiles) {
        start(profiles, "http://hooks.example.com/secret", started -> {
            assertRefused(started, "https://");
            assertThat(started).getFailure().rootCause().hasMessageNotContaining("secret");
        });
    }

    @ParameterizedTest
    @CsvSource({
            "https:///x", "http:///x", "https://", "https:x", "https://:8443/x",
            "example.com/hook", "//example.com/hook", "ftp://host/x", "https://exemple invalide/x"})
    void refusesAnInvalidUrlInEveryProfile(String url) {
        for (String profiles : new String[] {"", "prod", "dev", "test"}) {
            start(profiles, url, started -> assertRefused(started, "NOTIFICATION_WEBHOOK_URL"));
        }
    }

    @ParameterizedTest
    @CsvSource({
            "'',https://hooks.example.com/x", "prod,https://hooks.example.com/x", "prod,HTTPS://hooks.example.com:8443",
            "prod,'  https://hooks.example.com/x  '",
            "dev,http://localhost:9000/x", "dev,https://hooks.example.com/x",
            "test,http://localhost:9000/x", "test,https://hooks.example.com/x"})
    void usesTheWebhookWhenTheUrlIsAccepted(String profiles, String url) {
        start(profiles, url, started -> assertThat(started).hasNotFailed()
                .getBean(NotificationSender.class).isInstanceOf(WebhookNotificationSender.class));
    }

    @ParameterizedTest
    @CsvSource({"dev,''", "dev,'  '", "test,''", "test,'  '", "'local,dev',''"})
    void onlyLogsWithoutAUrlInDevAndTest(String profiles, String url) {
        start(profiles, url, started -> assertThat(started).hasNotFailed()
                .getBean(NotificationSender.class).isInstanceOf(LogNotificationSender.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "prod"})
    void startsWithBothNativeProvidersAndNoWebhook(String profiles) {
        start(profiles, "", started -> assertThat(started).hasNotFailed()
                .getBean(NotificationSender.class).isInstanceOf(RoutingNotificationSender.class), both());
    }

    @Test
    void aWebhookCoversTheChannelWithoutANativeProvider() {
        for (String[] provider : List.of(TWILIO, RESEND)) {
            start("prod", "https://hooks.example.com/x", started -> assertThat(started).hasNotFailed()
                    .getBean(NotificationSender.class).isInstanceOf(RoutingNotificationSender.class), provider);
        }
    }

    @Test
    void refusesAnUncoveredChannelOutsideDevAndTest() {
        start("prod", "", started -> assertRefused(started, "sans fournisseur : EMAIL."), TWILIO);
        start("prod", "", started -> assertRefused(started, "sans fournisseur : SMS."), RESEND);
        start("prod", "", started -> assertRefused(started, "sans fournisseur : SMS, EMAIL."));
    }

    /** Même avec un webhook valide : une variable oubliée est une erreur de déploiement, pas un choix. */
    @ParameterizedTest
    @MethodSource("partialConfigurations")
    void refusesAPartialProviderOutsideDevAndTest(String[] properties, String[] missing) {
        for (String profiles : new String[] {"", "prod"}) {
            for (String url : new String[] {"", "https://hooks.example.com/x"}) {
                start(profiles, url, started -> assertThat(started).getFailure().rootCause()
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("incomplète")
                        .hasMessageContainingAll(missing)
                        .hasMessageNotContainingAny(SECRETS), properties);
            }
        }
    }

    @ParameterizedTest
    @MethodSource("partialConfigurations")
    void ignoresAPartialProviderWithAWarningInDevAndTest(
            String[] properties, String[] missing, CapturedOutput output) {
        for (String profiles : new String[] {"dev", "test"}) {
            start(profiles, "", started -> assertThat(started).hasNotFailed()
                    .getBean(NotificationSender.class).isInstanceOf(LogNotificationSender.class), properties);
        }
        assertThat(output).contains("incomplète").contains(missing).doesNotContain(SECRETS);
    }

    static Stream<Arguments> partialConfigurations() {
        return Stream.of(
                partial(new String[] {TWILIO[0]}, "TWILIO_AUTH_TOKEN", "TWILIO_FROM_NUMBER"),
                partial(new String[] {TWILIO[1]}, "TWILIO_ACCOUNT_SID", "TWILIO_FROM_NUMBER"),
                partial(new String[] {TWILIO[0], TWILIO[1]}, "TWILIO_FROM_NUMBER"),
                partial(new String[] {TWILIO[0], TWILIO[2]}, "TWILIO_AUTH_TOKEN"),
                partial(new String[] {TWILIO[1], TWILIO[2]}, "TWILIO_ACCOUNT_SID"),
                partial(new String[] {RESEND[0]}, "RESEND_FROM_EMAIL"),
                partial(new String[] {RESEND[1]}, "RESEND_API_KEY"));
    }

    private static Arguments partial(String[] properties, String... missing) {
        return Arguments.of(properties, missing);
    }

    @ParameterizedTest
    @CsvSource({"twilio,TWILIO_BASE_URL", "resend,RESEND_BASE_URL"})
    void validatesTheBaseUrlOfAConfiguredProvider(String provider, String variable) {
        String property = "app.notifications." + provider + ".base-url=";
        String[] http = both(property + "http://localhost:9000");
        String[] invalid = both(property + "https:///x");

        start("prod", "", started -> assertThat(started).getFailure().rootCause()
                .isInstanceOf(IllegalArgumentException.class).hasMessageContainingAll(variable, "https://"), http);
        start("test", "", started -> assertThat(started).hasNotFailed(), http);
        for (String profile : new String[] {"prod", "test"}) {
            start(profile, "", started -> assertThat(started).getFailure().rootCause()
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(variable), invalid);
        }
    }

    /** The values documented and justified in docs/decisions.md; no administrator is alerted unless asked for. */
    @Test
    void usesTheDocumentedRetriesAndNoAlertByDefault() {
        start("prod", "https://hooks.example.com/x", started -> {
            assertThat(started.getBean(RetryProperties.class)).isEqualTo(new RetryProperties(5, Duration.ofSeconds(30),
                    Duration.ofMinutes(5), 0.25, Duration.ofSeconds(60), Duration.ofMinutes(5)));
            assertThat(started.getBean(OpsAlertProperties.class))
                    .isEqualTo(new OpsAlertProperties(false, Duration.ofMinutes(15)));
        });
    }

    /** Otherwise, another thread could take a message over while it is being sent. */
    @Test
    void refusesALeaseThatCouldEndDuringACall() {
        RetryProperties retry = new RetryProperties(5, Duration.ofSeconds(30), Duration.ofMinutes(5), 0.25,
                Duration.ofSeconds(7), Duration.ofMinutes(5));
        start("test", "", started -> assertThatThrownBy(() -> new NotificationDispatcher(null, null, null, null, retry,
                started.getBean(NotificationProperties.class), null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("claim-lease"));
    }

    /**
     * A STOP is only applied to the entries after the call to the provider, and the next messages to the contact wait as
     * well. 15 seconds is the timeout of Twilio on its webhook, and MySQL gives up on a lock after 50.
     */
    @ParameterizedTest
    @CsvSource({"10, 5, webhook", "2, 13, webhook", "0, 49, webhook", "45, 5, innodb_lock_wait_timeout",
            "2, 60, innodb_lock_wait_timeout"})
    void refusesTimeoutsThatAStopCannotWaitFor(int connect, int read, String reason) {
        assertThatThrownBy(() -> dispatcherWithTimeouts(connect, read)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("connect-timeout").hasMessageContaining("read-timeout")
                .hasMessageContaining(reason);
    }

    @ParameterizedTest
    @CsvSource({"2, 5", "4, 10"})
    void acceptsTimeoutsThatAStopCanWaitFor(int connect, int read) {
        assertThatCode(() -> dispatcherWithTimeouts(connect, read)).doesNotThrowAnyException();
    }

    private static void dispatcherWithTimeouts(int connect, int read) {
        // A lease long enough for any of them: only the other limits are tested.
        RetryProperties retry = new RetryProperties(5, Duration.ofSeconds(30), Duration.ofMinutes(5), 0.25,
                Duration.ofMinutes(10), Duration.ofMinutes(5));
        new NotificationDispatcher(null, null, null, null, retry, new NotificationProperties("",
                Duration.ofSeconds(connect), Duration.ofSeconds(read), new Twilio("", "", "", "", ""),
                new Resend("", "", ""), false), null, null, null, mock(PlatformTransactionManager.class));
    }

    /** Les variables de l'hôte ne doivent provoquer aucun envoi réel pendant les tests. */
    @Test
    void theTestProfileIgnoresTheProvidersOfTheHost() {
        application.withPropertyValues("spring.profiles.active=test")
                .withSystemProperties("TWILIO_ACCOUNT_SID=ACsecretsid", "TWILIO_AUTH_TOKEN=secret-token",
                        "TWILIO_FROM_NUMBER=+15005550006", "RESEND_API_KEY=re_secret",
                        "RESEND_FROM_EMAIL=offres@example.com")
                .run(started -> assertThat(started).hasNotFailed()
                        .getBean(NotificationSender.class).isInstanceOf(LogNotificationSender.class));
    }

    @Test
    void mapsTheEnvironmentVariablesOfTheProviders() {
        application.withPropertyValues("spring.profiles.active=prod", "NOTIFICATION_WEBHOOK_URL=",
                        "TWILIO_ACCOUNT_SID=ACsecretsid", "TWILIO_AUTH_TOKEN=secret-token",
                        "TWILIO_FROM_NUMBER=+15005550006", "RESEND_API_KEY=re_secret",
                        "RESEND_FROM_EMAIL=offres@example.com", "TWILIO_BASE_URL=", "RESEND_BASE_URL=")
                .run(started -> assertThat(started).hasNotFailed()
                        .getBean(NotificationSender.class).isInstanceOf(RoutingNotificationSender.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "prod", "staging"})
    void stillRefusesToStartWhenLogFallbackIsExplicitlyDisabled(String profiles) {
        start(profiles, "", started -> assertRefused(started, "sans fournisseur : SMS, EMAIL."),
                "app.notifications.allow-log-fallback=false");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "prod", "staging"})
    void logsOnlyWhenLogFallbackIsExplicitlyEnabled(String profiles, CapturedOutput output) {
        start(profiles, "", started -> assertThat(started).hasNotFailed()
                .getBean(NotificationSender.class).isInstanceOf(LogNotificationSender.class),
                "NOTIFICATION_ALLOW_LOG_FALLBACK=true");
        assertThat(output).contains("NOTIFICATION_ALLOW_LOG_FALLBACK=true");
    }

    @Test
    void logFallbackCoversOnlyTheChannelWithoutANativeProvider() {
        start("prod", "", started -> assertThat(started).hasNotFailed()
                .getBean(NotificationSender.class).isInstanceOf(RoutingNotificationSender.class),
                "app.notifications.allow-log-fallback=true", TWILIO[0], TWILIO[1], TWILIO[2]);
    }

    @Test
    void logFallbackDoesNotAcceptAPartialProvider() {
        start("prod", "", started -> assertThat(started).hasFailed(),
                "app.notifications.allow-log-fallback=true", "app.notifications.twilio.account-sid=ACsecretsid");
    }

    private static String[] both(String... extra) {
        return Stream.of(TWILIO, RESEND, extra).flatMap(Stream::of).toArray(String[]::new);
    }

    /**
     * Propriétés système simulées : prioritaires sur application-test.yml, qui fige des valeurs vides. Celles des
     * fournisseurs sont toujours fixées, pour ne pas dépendre des variables du poste.
     */
    private void start(String profiles, String url, ContextConsumer<AssertableApplicationContext> assertions,
            String... providers) {
        application.withPropertyValues("spring.profiles.active=" + profiles, "app.notifications.webhook-url=" + url)
                .withPropertyValues(NO_PROVIDER)
                .withPropertyValues(providers)
                .run(assertions);
    }

    private static void assertRefused(AssertableApplicationContext started, String reason) {
        assertThat(started).getFailure().rootCause().isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NOTIFICATION_WEBHOOK_URL").hasMessageContaining(reason);
    }
}
