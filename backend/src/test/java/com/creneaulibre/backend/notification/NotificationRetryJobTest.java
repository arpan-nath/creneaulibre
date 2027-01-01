package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.creneaulibre.backend.FixedClockConfig;
import com.creneaulibre.backend.MutableClock;
import com.creneaulibre.backend.config.FatalErrorShutdown;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import java.util.Collections;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** With the executor of the application, whose threads are all busy, and more due messages than it can take. */
@ExtendWith(OutputCaptureExtension.class)
@Timeout(30)
class NotificationRetryJobTest {

    private static final QueuedNotification NOTIFICATION = new QueuedNotification(5, Channel.SMS);

    private final CountDownLatch release = new CountDownLatch(1);
    private final ThreadPoolTaskExecutor executor = new NotificationConfig().notificationExecutor();
    private final NotificationOutbox outbox = mock();
    private BlockingQueue<Runnable> queue;
    private OfferNotificationListener listener;
    private NotificationRetryJob job;

    @BeforeEach
    void occupyTheThreads() {
        executor.afterPropertiesSet();
        queue = executor.getThreadPoolExecutor().getQueue();
        for (int i = 0; i < NotificationConfig.CORE_POOL_SIZE; i++) {
            executor.execute(this::waitForTheEnd);
        }
        listener = new OfferNotificationListener(StubDispatcher.to(id -> waitForTheEnd()), executor,
                mock(FatalErrorShutdown.class));
        job = new NotificationRetryJob(outbox, listener, new MutableClock(FixedClockConfig.NOW));
        when(outbox.findDue(any(), anyInt())).thenAnswer(
                call -> Collections.nCopies(call.getArgument(1), NOTIFICATION));
    }

    @AfterEach
    void stop() {
        release.countDown();
        executor.shutdown();
    }

    /** Half of the free places at most, so that the new offers can still be submitted. */
    @ParameterizedTest
    @CsvSource({"1000, 200", "400, 200", "399, 199", "10, 5", "2, 1", "1, 0", "0, 0"})
    void neverFillsTheQueue(int free, int submitted, CapturedOutput output) {
        leaveFree(free);

        job.dispatchDue();

        assertThat(queue.remainingCapacity()).isEqualTo(free - submitted);
        assertThat(executor.getPoolSize()).isEqualTo(NotificationConfig.CORE_POOL_SIZE);
        assertThat(output).doesNotContain("rejeté");
    }

    @Test
    void doesNotEvenReadTheOutboxWithoutAnyFreePlace() {
        leaveFree(0);

        job.dispatchDue();

        verify(outbox, never()).findDue(any(), anyInt());
    }

    @Test
    void theListenerKnowsTheFreePlacesOfTheExecutor() {
        assertThat(listener.remainingCapacity()).isEqualTo(NotificationConfig.QUEUE_CAPACITY);
        leaveFree(3);
        assertThat(listener.remainingCapacity()).isEqualTo(3);
    }

    private void leaveFree(int places) {
        while (queue.remainingCapacity() > places) {
            executor.execute(this::waitForTheEnd);
        }
    }

    private void waitForTheEnd() {
        try {
            release.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
