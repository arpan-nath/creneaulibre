package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.ContextConsumer;

/** Choix de l'expéditeur selon le profil et l'URL, avec le vrai application.yml. */
class NotificationConfigTest {

    private final ApplicationContextRunner bare = new ApplicationContextRunner()
            .withInitializer(context -> context.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
            .withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
            .withUserConfiguration(NotificationConfig.class);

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

    /** Propriété système simulée : prioritaire sur application-test.yml, qui fige une URL vide. */
    private void start(String profiles, String url, ContextConsumer<AssertableApplicationContext> assertions) {
        application.withPropertyValues("spring.profiles.active=" + profiles, "app.notifications.webhook-url=" + url)
                .run(assertions);
    }

    private static void assertRefused(AssertableApplicationContext started, String reason) {
        assertThat(started).getFailure().rootCause().isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NOTIFICATION_WEBHOOK_URL").hasMessageContaining(reason);
    }
}
