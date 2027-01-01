package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.creneaulibre.backend.config.FatalErrorShutdown;
import com.creneaulibre.backend.config.RecordingExit;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.util.StringUtils;

/** Le véritable exécuteur, saturé par un service d'envoi bloqué. */
@ExtendWith(OutputCaptureExtension.class)
class NotificationExecutorTest {

    private static final int CAPACITY = NotificationConfig.MAX_POOL_SIZE + NotificationConfig.QUEUE_CAPACITY;
    private static final int EXCESS = 3;

    private static final QueuedNotification NOTIFICATION = new QueuedNotification(5, Channel.SMS);

    private final RecordingExit exit = new RecordingExit(false);
    private final FatalErrorShutdown fatalErrors =
            new FatalErrorShutdown(mock(ApplicationContext.class), exit, Duration.ofMinutes(1));

    @Test
    void anUnexpectedFailureOfTheExecutorLeaksNothing(CapturedOutput output) {
        OfferNotificationListener listener = new OfferNotificationListener(mock(), task -> {
            throw new IllegalStateException("Refused for Marie, +15145550199",
                    new IllegalArgumentException("/claim/abc"));
        }, fatalErrors);

        assertThatCode(() -> listener.onOffersCreated(new OffersCreatedEvent(List.of(NOTIFICATION))))
                .doesNotThrowAnyException();

        assertThat(output).contains("Envoi SMS abandonné", "IllegalStateException", "Caused by: ", "\tat ")
                .doesNotContain("Marie", "+15145550199", "/claim/abc");
    }

    /**
     * Each thread keeps a connection during the call to the provider: with a slow one, the requests must still have the
     * 10 that HikariCP gives by default.
     */
    @Test
    void theSendingsLeaveEnoughConnectionsToTheRequests() throws Exception {
        Object size = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                .getFirst().getProperty("spring.datasource.hikari.maximum-pool-size");

        assertThat((Integer) size).isGreaterThanOrEqualTo(NotificationConfig.MAX_POOL_SIZE + 10);
    }

    @Test
    @Timeout(30)
    void aFullQueueRejectsAndLogsWithoutDisturbingTheCaller(CapturedOutput output) throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger sent = new AtomicInteger();
        Set<String> threads = ConcurrentHashMap.newKeySet();
        NotificationDispatcher blocked = StubDispatcher.to(notification -> {
            threads.add(Thread.currentThread().getName());
            try {
                release.await();
                sent.incrementAndGet();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        ThreadPoolTaskExecutor executor = new NotificationConfig().notificationExecutor();
        // Appelé par Spring dans l'application.
        executor.afterPropertiesSet();
        try {
            OfferNotificationListener listener = new OfferNotificationListener(blocked, executor, fatalErrors);

            assertThatCode(() -> listener.onOffersCreated(
                    new OffersCreatedEvent(Collections.nCopies(CAPACITY + EXCESS, NOTIFICATION))))
                    .doesNotThrowAnyException();

            assertThat(executor.getThreadPoolExecutor().getQueue()).hasSize(NotificationConfig.QUEUE_CAPACITY);
            assertThat(executor.getPoolSize()).isEqualTo(NotificationConfig.MAX_POOL_SIZE);
            assertThat(StringUtils.countOccurrencesOf(output.getAll(), "Envoi SMS rejeté")).isEqualTo(EXCESS);
            assertThat(output).doesNotContain("+15145550199", "/claim/abc");
        } finally {
            release.countDown();
            // Attend la fin des envois acceptés.
            executor.shutdown();
        }
        assertThat(executor.getThreadPoolExecutor().awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        assertThat(sent).hasValue(CAPACITY);
        assertThat(threads).allMatch(name -> name.startsWith("notification-"));
    }

    @Test
    void anUnexpectedFailureOfTheExecutorIsLoggedWithoutItsMessages(CapturedOutput output) {
        // The sender is never reached.
        OfferNotificationListener listener = new OfferNotificationListener(null, task -> {
            throw new IllegalStateException("Refused: Marie, +15145550199",
                    new IllegalArgumentException("http://localhost:3000/claim/abc"));
        }, fatalErrors);

        assertThatCode(() -> listener.onOffersCreated(new OffersCreatedEvent(List.of(NOTIFICATION))))
                .doesNotThrowAnyException();

        assertThat(output).contains("Envoi SMS abandonné", "java.lang.IllegalStateException", "\tat ",
                "Caused by: java.lang.IllegalArgumentException");
        assertThat(output).doesNotContain("Marie", "+15145550199", "/claim/abc");
    }

    /** Synchronous: the error reaches the test instead of killing a thread, as in SendingErrorShutdownTest. */
    @Test
    void anErrorOfTheSenderIsThrownAgain(CapturedOutput output) {
        Error error = new NoClassDefFoundError("Refused: Marie, +15145550199");
        OfferNotificationListener listener = new OfferNotificationListener(StubDispatcher.to(notification -> {
            throw error;
        }), new SyncTaskExecutor(), fatalErrors);

        assertThatThrownBy(() -> listener.onOffersCreated(new OffersCreatedEvent(List.of(NOTIFICATION))))
                .isSameAs(error);

        assertLoggedOnceThenShutDown(output, "java.lang.NoClassDefFoundError");
    }

    /** For example when the JVM cannot create a thread. The next notifications are not submitted to a broken JVM. */
    @Test
    void anErrorOfTheExecutorIsThrownAgain(CapturedOutput output) {
        Error error = new OutOfMemoryError("Refused: Marie, +15145550199");
        AtomicInteger calls = new AtomicInteger();
        // The sender is never reached.
        OfferNotificationListener listener = new OfferNotificationListener(null, task -> {
            calls.incrementAndGet();
            throw error;
        }, fatalErrors);

        assertThatThrownBy(() -> listener.onOffersCreated(new OffersCreatedEvent(List.of(NOTIFICATION, NOTIFICATION))))
                .isSameAs(error);

        assertThat(calls).hasValue(1);
        assertLoggedOnceThenShutDown(output, "java.lang.OutOfMemoryError");
    }

    private void assertLoggedOnceThenShutDown(CapturedOutput output, String type) {
        exit.awaitCalls("close 1", "exit 1");
        assertThat(StringUtils.countOccurrencesOf(output.getAll(), type)).isEqualTo(1);
        assertThat(output).doesNotContain("Marie", "+15145550199");
    }

    @Test
    void anExceptionOfTheSenderOrOfTheExecutorDoesNotStopTheOthers(CapturedOutput output) {
        AtomicInteger sent = new AtomicInteger();
        AtomicInteger submitted = new AtomicInteger();
        OfferNotificationListener listener = new OfferNotificationListener(StubDispatcher.to(notification -> {
            if (sent.incrementAndGet() == 1) {
                throw new IllegalStateException("Refused: Marie, +15145550199");
            }
        }), task -> {
            if (submitted.incrementAndGet() == 1) {
                throw new UnsupportedOperationException("Refused: Marie, +15145550199");
            }
            task.run();
        }, fatalErrors);

        assertThatCode(() -> listener.onOffersCreated(new OffersCreatedEvent(Collections.nCopies(3, NOTIFICATION))))
                .doesNotThrowAnyException();

        assertThat(exit.calls()).isEmpty();
        assertThat(submitted).hasValue(3);
        assertThat(sent).hasValue(2);
        assertThat(output).contains("Envoi SMS abandonné", "java.lang.UnsupportedOperationException",
                "Échec d'envoi SMS", "java.lang.IllegalStateException");
        assertThat(output).doesNotContain("Marie", "+15145550199");
    }
}
