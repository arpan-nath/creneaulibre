package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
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
import java.time.Duration;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** With the executor of the application, whose threads are all busy, and more due messages than it can take. */
@ExtendWith(OutputCaptureExtension.class)
@Timeout(30)
class NotificationRetryJobTest {

    private final CountDownLatch release = new CountDownLatch(1);
    private final ThreadPoolTaskExecutor executor = new NotificationConfig().notificationExecutor();
    private final NotificationOutbox outbox = mock();
    /** Ids given to the dispatcher. */
    private final List<Long> dispatched = new CopyOnWriteArrayList<>();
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
        listener = new OfferNotificationListener(StubDispatcher.to(id -> {
            waitForTheEnd();
            dispatched.add(id);
        }), executor,
                mock(FatalErrorShutdown.class));
        job = new NotificationRetryJob(outbox, listener, new MutableClock(FixedClockConfig.NOW));
        due(Integer.MAX_VALUE);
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

    /** The rows are still due while their messages wait for a thread: no claim protects them yet. */
    @Test
    void aMessageAlreadyInTheQueueIsNotSubmittedAgain() throws Exception {
        due(3);

        job.dispatchDue();
        job.dispatchDue();
        job.dispatchDue();

        assertThat(queue).hasSize(3);
        finish();
        assertThat(dispatched).containsExactlyInAnyOrder(1L, 2L, 3L);
    }

    /** Those of a cancellation as well, which are submitted right after the commit. */
    @Test
    void aMessageSubmittedByAnEventIsNotSubmittedAgain() {
        due(1);
        listener.onOffersCreated(new OffersCreatedEvent(List.of(new QueuedNotification(1, Channel.SMS))));

        job.dispatchDue();

        assertThat(queue).hasSize(1);
    }

    /** The oldest due rows can all be in the queue already: the next ones must not wait for them. */
    @Test
    void theMessagesInTheQueueDoNotHideTheNextOnes() throws Exception {
        due(250);

        job.dispatchDue();
        assertThat(queue).hasSize(200);
        job.dispatchDue();

        assertThat(queue).hasSize(250);
        finish();
        assertThat(dispatched).hasSize(250).doesNotHaveDuplicates();
    }

    /** Otherwise, a message that failed once would never be tried again. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aMessageCanBeSubmittedAgainOnceItWasDispatched(boolean failing) {
        listener = new OfferNotificationListener(StubDispatcher.to(id -> {
            waitForTheEnd();
            dispatched.add(id);
            if (failing) {
                throw new IllegalStateException("x");
            }
        }), executor, mock(FatalErrorShutdown.class));
        job = new NotificationRetryJob(outbox, listener, new MutableClock(FixedClockConfig.NOW));
        due(1);
        job.dispatchDue();
        release.countDown();
        await().atMost(Duration.ofSeconds(10)).until(() -> dispatched.size() == 1);

        job.dispatchDue();

        await().atMost(Duration.ofSeconds(10)).until(() -> dispatched.equals(List.of(1L, 1L)));
    }

    /** Nothing remembers a task that the executor lost: its message is not forgotten with it. */
    @Test
    void aMessageWhoseTaskWasLostIsSubmittedAgain() {
        due(1);
        job.dispatchDue();
        queue.clear();

        job.dispatchDue();

        assertThat(queue).hasSize(1);
    }

    /** Rows 1 to count, the oldest first. */
    private void due(int count) {
        when(outbox.findDue(any(), anyInt())).thenAnswer(call -> LongStream.rangeClosed(
                1, Math.min(count, call.<Integer>getArgument(1)))
                .mapToObj(id -> new QueuedNotification(id, Channel.SMS)).toList());
    }

    private void finish() throws InterruptedException {
        release.countDown();
        executor.shutdown();
        assertThat(executor.getThreadPoolExecutor().awaitTermination(20, TimeUnit.SECONDS)).isTrue();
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
