package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.service.OfferExpirationService;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

@IntegrationTest
class ExpirationSchedulingTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(OfferExpirationService.class, () -> mock(OfferExpirationService.class))
            .withUserConfiguration(ExpirationSchedulingConfig.class);

    @Autowired
    private ApplicationContext context;

    @Test
    void isDisabledInTheTestProfile() {
        assertThat(context.getBeansOfType(ScheduledTaskHolder.class)).isEmpty();
        assertThat(context.getBeansOfType(OfferExpirationService.class)).hasSize(1);
    }

    @Test
    void runsAtTheConfiguredInterval() {
        runner.withPropertyValues("app.expiration.interval=45s").run(started ->
                assertThat(started.getBean(ScheduledTaskHolder.class).getScheduledTasks()).singleElement()
                        .satisfies(task -> assertThat(((FixedDelayTask) task.getTask()).getIntervalDuration())
                                .isEqualTo(Duration.ofSeconds(45))));
    }

    @Test
    void canBeDisabled() {
        runner.withPropertyValues("app.expiration.interval=45s", "app.expiration.enabled=false").run(started ->
                assertThat(started).doesNotHaveBean(ScheduledTaskHolder.class));
    }
}
