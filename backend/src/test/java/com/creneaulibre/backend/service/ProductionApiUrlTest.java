package com.creneaulibre.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** In production, the one-click unsubscribe link and the other API links must use an HTTPS address of the API. */
class ProductionApiUrlTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(PropertyPlaceholderAutoConfiguration.class, PublicLinks.class,
                    ProductionApiUrlCheck.class)
            .withPropertyValues("spring.config.location=classpath:/application.yml",
                    "APP_PUBLIC_BASE_URL=https://creneaulibre.ca");

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "http://api.creneaulibre.ca", "api.creneaulibre.ca", "https://",
            "ftp://api.creneaulibre.ca", "https://exa mple.com"})
    void productionRefusesToStartWithoutAnHttpsApiUrl(String value) {
        runner.withPropertyValues("spring.profiles.active=prod", "APP_API_PUBLIC_BASE_URL=" + value)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context).getFailure().rootCause().hasMessageContaining("APP_API_PUBLIC_BASE_URL")
                            .hasMessageContaining("https://");
                });
    }

    @Test
    void productionStartsWithAnHttpsApiUrl() {
        runner.withPropertyValues("spring.profiles.active=prod", "APP_API_PUBLIC_BASE_URL=https://api.creneaulibre.ca/")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(PublicLinks.class).oneClickUnsubscribeUrl("abc"))
                            .isEqualTo("https://api.creneaulibre.ca/api/public/unsubscribe/abc");
                });
    }

    @ParameterizedTest
    @CsvSource({"dev, '', https://creneaulibre.ca", "test, '', http://localhost:8080",
            "dev, http://localhost:8080, http://localhost:8080", "test, http://localhost:8080, http://localhost:8080"})
    void otherProfilesKeepTheirPreviousBehavior(String profile, String value, String expected) {
        // The test profile fixes app.api-public-base-url, whatever the environment.
        runner.withPropertyValues("spring.profiles.active=" + profile, "APP_API_PUBLIC_BASE_URL=" + value)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(PublicLinks.class).oneClickUnsubscribeUrl("abc"))
                            .isEqualTo(expected + "/api/public/unsubscribe/abc");
                });
    }

    @Test
    void testProfileFallsBackToTheFrontendWhenItsApiUrlIsBlank() {
        runner.withPropertyValues("spring.profiles.active=test", "app.api-public-base-url=",
                        "app.public-base-url=https://creneaulibre.ca")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(PublicLinks.class).oneClickUnsubscribeUrl("abc"))
                            .isEqualTo("https://creneaulibre.ca/api/public/unsubscribe/abc");
                });
    }
}
