package com.creneaulibre.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.config.ClockConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/** Charge le vrai application.yml, sans profil : les conditions d'un déploiement. */
class JwtConfigTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(JwtConfig.class, ClockConfig.class);

    @ParameterizedTest
    @ValueSource(strings = {"", "0123456789012345678901234567890"})
    void refusesToStartWithAMissingOrShortSecret(String secret) {
        context.withPropertyValues("JWT_SECRET=" + secret).run(started ->
                assertThat(started).getFailure().rootCause().hasMessageContaining("256 bits"));
    }

    @Test
    void refusesToStartWithoutAValidity() {
        context.withPropertyValues("JWT_SECRET=" + "s".repeat(32), "JWT_EXPIRATION=0s").run(started ->
                assertThat(started).getFailure().rootCause().hasMessageContaining("JWT_EXPIRATION"));
    }

    @Test
    void startsWithA256BitSecret() {
        context.withPropertyValues("JWT_SECRET=" + "s".repeat(32)).run(started ->
                assertThat(started).hasNotFailed().hasSingleBean(JwtDecoder.class));
    }

    @Test
    void theDevProfileProvidesASecret() {
        context.withPropertyValues("spring.profiles.active=dev").run(started ->
                assertThat(started).hasNotFailed());
    }
}
