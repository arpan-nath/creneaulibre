package com.creneaulibre.backend.billing;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

/** Freezes the default of production: 20 seconds, read from the main configuration without any test override. */
class StripeTimeoutDefaultTest {

    private static final Path MAIN_CONFIGURATION = Path.of("src/main/resources/application.yml").toAbsolutePath();

    @Configuration(proxyBeanMethods = false)
    @Import({StripeConfig.class, StripeClient.class, PropertyPlaceholderAutoConfiguration.class})
    static class ClientConfiguration {
        @Bean
        RestClient.Builder restClientBuilder() {
            return RestClient.builder();
        }
    }

    @Test
    void productionWaitsTwentySecondsForStripeByDefault() {
        new ApplicationContextRunner()
                .withInitializer(context -> {
                    var sources = context.getEnvironment().getPropertySources();
                    sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                    sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
                    context.getBeanFactory().setConversionService(ApplicationConversionService.getSharedInstance());
                })
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(ClientConfiguration.class)
                .withPropertyValues("spring.config.location=" + MAIN_CONFIGURATION.toUri(),
                        "spring.profiles.active=prod")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getEnvironment().getProperty("app.stripe.timeout")).isEqualTo("20s");
                    StripeClient stripe = context.getBean(StripeClient.class);
                    Object restClient = ReflectionTestUtils.getField(stripe, "client");
                    Object factory = ReflectionTestUtils.getField(restClient, "clientRequestFactory");
                    assertThat(factory).isInstanceOf(JdkClientHttpRequestFactory.class);
                    assertThat(ReflectionTestUtils.getField(factory, "readTimeout"))
                            .isEqualTo(Duration.ofSeconds(20));
                });
    }
}
