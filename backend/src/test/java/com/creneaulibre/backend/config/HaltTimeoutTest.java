package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.notification.NotificationRetryJob;
import com.creneaulibre.backend.service.DemoClinicCleanupService;
import com.creneaulibre.backend.service.OfferExpirationService;
import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.LifecycleAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.Import;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.scheduling.concurrent.ExecutorConfigurationSupport;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The halt must not interrupt a graceful shutdown. The timeouts are read from the beans of the whole application, with a
 * real web server and the scheduler, and not from the constants of the code.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.expiration.enabled=true", "app.demo-cleanup.enabled=true", "app.notification.retry.enabled=true"})
@ActiveProfiles("test")
@Import(RecordingExit.Config.class)
class HaltTimeoutTest {

    /** The scheduled tasks run, but change nothing. */
    @MockitoBean
    private OfferExpirationService expiration;

    @MockitoBean
    private DemoClinicCleanupService demoCleanup;

    @MockitoBean
    private NotificationRetryJob retries;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private FatalErrorShutdown fatalErrors;

    @Test
    void theHaltComesAfterAllTheConfiguredTimeouts() {
        // Spring stops the phases one after the other, each with its own timeout, then destroys the executors. It only
        // waits for the SmartLifecycle beans.
        Object processor = context.getBean(AbstractApplicationContext.LIFECYCLE_PROCESSOR_BEAN_NAME);
        long perPhase = (long) ReflectionTestUtils.getField(processor, "timeoutPerShutdownPhase");
        Map<?, ?> specific = (Map<?, ?>) ReflectionTestUtils.getField(processor, "timeoutsForShutdownPhases");
        Set<Integer> phases = context.getBeansOfType(SmartLifecycle.class).values().stream()
                .map(SmartLifecycle::getPhase)
                .collect(Collectors.toSet());
        Collection<ExecutorConfigurationSupport> executors =
                context.getBeansOfType(ExecutorConfigurationSupport.class).values();
        long executorsMillis = executors.stream()
                .mapToLong(bean -> (long) ReflectionTestUtils.getField(bean, "awaitTerminationMillis"))
                .sum();

        // Otherwise, this test would prove nothing.
        assertThat(executors).hasAtLeastOneElementOfType(ThreadPoolTaskExecutor.class)
                .hasAtLeastOneElementOfType(ThreadPoolTaskScheduler.class);
        assertThat(phases).as("phases, including the real web server").hasSizeGreaterThanOrEqualTo(3);
        assertThat(specific).isEmpty();
        assertThat(perPhase).isPositive();
        assertThat(executorsMillis).isPositive();

        assertThat(fatalErrors.haltTimeout())
                .isGreaterThan(Duration.ofMillis(phases.size() * perPhase + executorsMillis));
    }

    @Test
    void theHaltFollowsTheConfiguredTimeoutOfThePhases() {
        new ApplicationContextRunner()
                .withBean(ApplicationExit.class, () -> new RecordingExit(false))
                .withUserConfiguration(FatalErrorShutdown.class)
                .withConfiguration(AutoConfigurations.of(LifecycleAutoConfiguration.class))
                .withPropertyValues("spring.lifecycle.timeout-per-shutdown-phase=5m")
                .run(context -> assertThat(context.getBean(FatalErrorShutdown.class).haltTimeout())
                        .isGreaterThan(Duration.ofMinutes(4 * 5)));
    }
}
