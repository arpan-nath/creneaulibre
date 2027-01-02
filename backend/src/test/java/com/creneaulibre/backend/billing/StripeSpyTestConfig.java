package com.creneaulibre.backend.billing;

import org.mockito.Mockito;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** Wraps the package-private Stripe client in a mock, which still delegates to the local test server. */
@TestConfiguration
public class StripeSpyTestConfig {

    @Bean
    static BeanPostProcessor stripeClientSpy() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                return bean instanceof StripeClient ? Mockito.spy(bean) : bean;
            }
        };
    }
}
