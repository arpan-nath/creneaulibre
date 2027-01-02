package com.creneaulibre.backend.consent;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Loads the real application.yml without a profile: deployment startup conditions for CONTACT_HASH_KEY. */
class ContactHashConfigTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(ContactHashConfig.class, ContactHasher.class);

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "not!valid!base64!!!"})
    void refusesToStartWithMissingOrInvalidBase64Key(String key) {
        context.withPropertyValues("CONTACT_HASH_KEY=" + key).run(started ->
                assertThat(started).getFailure().rootCause().hasMessageContaining("CONTACT_HASH_KEY"));
    }

    @Test
    void refusesToStartWithKeyShorterThan32DecodedBytes() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[31]);
        context.withPropertyValues("CONTACT_HASH_KEY=" + shortKey).run(started ->
                assertThat(started).getFailure().rootCause()
                        .hasMessageContaining("CONTACT_HASH_KEY")
                        .hasMessageContaining("32")
                        .hasMessageNotContaining(shortKey));
    }

    @Test
    void startsWithA32ByteAndA48ByteBase64KeyAndNeverLogsIt() {
        String key32 = Base64.getEncoder().encodeToString("01234567890123456789012345678901".getBytes());
        context.withPropertyValues("CONTACT_HASH_KEY=" + key32).run(started -> {
            assertThat(started).hasNotFailed().hasSingleBean(ContactHasher.class);
            assertThat(started.getBean(ContactHashProperties.class).toString()).doesNotContain(key32);
        });

        String key48 = Base64.getEncoder().encodeToString("012345678901234567890123456789012345678901234567".getBytes());
        context.withPropertyValues("CONTACT_HASH_KEY=" + key48).run(started ->
                assertThat(started).hasNotFailed().hasSingleBean(ContactHasher.class));
    }

    @Test
    void theDevProfileProvidesAValidKey() {
        context.withPropertyValues("spring.profiles.active=dev").run(started ->
                assertThat(started).hasNotFailed().hasSingleBean(ContactHasher.class));
    }
}
