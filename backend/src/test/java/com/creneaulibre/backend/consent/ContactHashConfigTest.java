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


    /** The variable is completely absent, as when it was never defined: no fallback may supply a key. */
    @Test
    void refusesToStartWhenTheEnvironmentVariableIsCompletelyAbsent() {
        withoutContactHashKey().run(started -> {
            assertThat(started).hasFailed();
            assertThat(started).getFailure().rootCause().hasMessageContaining("CONTACT_HASH_KEY must be set");
        });
    }

    /** The removal also strips the variable when the host defines it, before and after application.yml is loaded. */
    @Test
    void removesTheVariableProvidedByTheHost() {
        String key = Base64.getEncoder().encodeToString("012345678901234567890123456789012345678901234567".getBytes());
        new ApplicationContextRunner()
                .withInitializer(started -> started.getEnvironment().getPropertySources().addFirst(
                        new org.springframework.core.env.MapPropertySource("host",
                                java.util.Map.of("CONTACT_HASH_KEY", key, "OTHER_VARIABLE", "kept"))))
                .withInitializer(started -> removeContactHashKey(started.getEnvironment()))
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withInitializer(started -> {
                    assertThat(started.getEnvironment().containsProperty("CONTACT_HASH_KEY")).isFalse();
                    assertThat(started.getEnvironment().getProperty("OTHER_VARIABLE")).isEqualTo("kept");
                })
                .withUserConfiguration(ContactHashConfig.class, ContactHasher.class)
                .run(started -> assertThat(started).getFailure().rootCause()
                        .hasMessageContaining("CONTACT_HASH_KEY must be set"));
    }

    private ApplicationContextRunner withoutContactHashKey() {
        return new ApplicationContextRunner()
                .withInitializer(started -> removeContactHashKey(started.getEnvironment()))
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withInitializer(started -> {
                    removeContactHashKey(started.getEnvironment());
                    assertThat(started.getEnvironment().containsProperty("CONTACT_HASH_KEY")).isFalse();
                })
                .withUserConfiguration(ContactHashConfig.class, ContactHasher.class);
    }

    /** Deletes CONTACT_HASH_KEY and any alternate property for the same setting from every property source. */
    private static void removeContactHashKey(org.springframework.core.env.ConfigurableEnvironment environment) {
        var sources = environment.getPropertySources();
        java.util.List<org.springframework.core.env.PropertySource<?>> snapshot = new java.util.ArrayList<>();
        sources.forEach(snapshot::add);
        for (var source : snapshot) {
            if (source instanceof org.springframework.core.env.CompositePropertySource) {
                continue; // application.yml and other configuration files: their own key is under app.contact-hash.
            }
            if (source.getProperty("CONTACT_HASH_KEY") != null
                    || source.getProperty("app.contact-hash.key") != null) {
                if (!(source instanceof org.springframework.core.env.EnumerablePropertySource<?> enumerable)) {
                    sources.remove(source.getName());
                    continue;
                }
                java.util.Map<String, Object> remaining = new java.util.LinkedHashMap<>();
                for (String name : enumerable.getPropertyNames()) {
                    if (!name.equals("CONTACT_HASH_KEY") && !name.equals("app.contact-hash.key")) {
                        remaining.put(name, enumerable.getProperty(name));
                    }
                }
                if (source instanceof org.springframework.core.env.SystemEnvironmentPropertySource) {
                    sources.replace(source.getName(),
                            new org.springframework.core.env.SystemEnvironmentPropertySource(source.getName(), remaining));
                } else {
                    sources.replace(source.getName(),
                            new org.springframework.core.env.MapPropertySource(source.getName(), remaining));
                }
            }
        }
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
