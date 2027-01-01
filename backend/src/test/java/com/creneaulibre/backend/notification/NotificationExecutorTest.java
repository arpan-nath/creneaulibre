package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.creneaulibre.backend.notification.OfferNotification.Channel;
import java.time.Instant;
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
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.util.StringUtils;

/** Le véritable exécuteur, saturé par un service d'envoi bloqué. */
@ExtendWith(OutputCaptureExtension.class)
class NotificationExecutorTest {

    private static final int CAPACITY = NotificationConfig.MAX_POOL_SIZE + NotificationConfig.QUEUE_CAPACITY;
    private static final int EXCESS = 3;

    private static final OfferNotification NOTIFICATION = new OfferNotification(
            Channel.SMS, "+15145550199", "http://localhost:3000/claim/abc", "Marie", "Clinique Rosemont",
            "Nettoyage dentaire", Instant.parse("2027-01-15T14:30:00Z"), Instant.parse("2027-01-15T12:30:00Z"),
            7L, null, null);

    @Test
    void anUnexpectedFailureOfTheExecutorLeaksNothing(CapturedOutput output) {
        OfferNotificationListener listener = new OfferNotificationListener(mock(), task -> {
            throw new IllegalStateException("Refused for Marie, +15145550199",
                    new IllegalArgumentException("/claim/abc"));
        });

        assertThatCode(() -> listener.onOffersCreated(new OffersCreatedEvent(List.of(NOTIFICATION))))
                .doesNotThrowAnyException();

        assertThat(output).contains("Envoi SMS abandonné", "IllegalStateException", "Caused by: ", "\tat ")
                .doesNotContain("Marie", "+15145550199", "/claim/abc");
    }

    @Test
    @Timeout(30)
    void aFullQueueRejectsAndLogsWithoutDisturbingTheCaller(CapturedOutput output) throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger sent = new AtomicInteger();
        Set<String> threads = ConcurrentHashMap.newKeySet();
        ConsentGatedNotificationSender blocked = mock();
        doAnswer(invocation -> {
            threads.add(Thread.currentThread().getName());
            try {
                release.await();
                sent.incrementAndGet();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        }).when(blocked).send(any());
        ThreadPoolTaskExecutor executor = new NotificationConfig().notificationExecutor();
        // Appelé par Spring dans l'application.
        executor.afterPropertiesSet();
        try {
            OfferNotificationListener listener = new OfferNotificationListener(blocked, executor);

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
}
