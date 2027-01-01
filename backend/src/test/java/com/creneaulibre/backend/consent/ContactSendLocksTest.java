package com.creneaulibre.backend.consent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.domain.ContactChannel;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** The stripes by themselves, in the real database; ContactLockTest checks who takes which one, and when. */
@IntegrationTest
@Timeout(60)
class ContactSendLocksTest {

    @Autowired
    private ContactSendLocks locks;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    private final ExecutorService threads = Executors.newCachedThreadPool();
    private TransactionTemplate transaction;

    @BeforeEach
    void readCommitted() {
        transaction = new TransactionTemplate(transactions);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @AfterEach
    void stop() {
        threads.shutdownNow();
    }

    /** Blocked by the second one, it holds the first one and not the third one yet, whatever the order of the request. */
    @Test
    void severalStripesAreTakenOnceEachByIncreasingNumber() throws Exception {
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> second = threads.submit(() -> transaction.execute(status -> {
            locks.acquire(List.of(20));
            held.countDown();
            return awaited(release);
        }));
        assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();
        CountDownLatch taken = new CountDownLatch(1);
        CountDownLatch end = new CountDownLatch(1);
        Future<?> all = threads.submit(() -> transaction.execute(status -> {
            locks.acquire(List.of(30, 10, 20, 10, 30));
            taken.countDown();
            return awaited(end);
        }));

        await().atMost(Duration.ofSeconds(8)).until(() -> locked().contains(10));
        Thread.sleep(300);
        assertThat(locked()).containsExactly(10, 20);
        assertThat(all).isNotDone();
        release.countDown();
        second.get(10, TimeUnit.SECONDS);

        assertThat(taken.await(10, TimeUnit.SECONDS)).isTrue();
        assertThat(locked()).containsExactly(10, 20, 30);
        end.countDown();
        all.get(10, TimeUnit.SECONDS);
        assertThat(locked()).isEmpty();
    }

    @RepeatedTest(5)
    void oppositeOrdersDoNotDeadlock() throws Exception {
        List<Integer> stripes = IntStream.range(100, 120).boxed().toList();
        CyclicBarrier start = new CyclicBarrier(8);
        List<Future<?>> all = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            List<Integer> order = i % 2 == 0 ? stripes : stripes.reversed();
            all.add(threads.submit(() -> {
                start.await();
                return transaction.execute(status -> {
                    locks.acquire(order);
                    return null;
                });
            }));
        }
        for (Future<?> one : all) {
            one.get(20, TimeUnit.SECONDS);
        }
    }

    /** Nothing would be locked: better not to send. The number, which comes from a contact, is not in the message. */
    @Test
    void aMissingStripeIsAnErrorThatDoesNotNameIt() {
        assertThatThrownBy(() -> transaction.execute(status -> {
            locks.acquire(List.of(ContactSendLocks.STRIPES));
            return null;
        })).isInstanceOf(IllegalStateException.class).message().doesNotContainPattern("\\d");
    }

    /** Otherwise, the messages would wait for each other more than expected. */
    @Test
    void theContactsAreSpreadOverAllTheStripes() {
        Set<Integer> used = IntStream.range(0, 50_000)
                .map(i -> ContactSendLocks.stripeOf(ContactChannel.SMS, null, "+1514%07d".formatted(i)))
                .boxed().collect(Collectors.toSet());

        // Each one is missed with a probability of e^-12.
        assertThat(used).hasSizeGreaterThan(4_090).allMatch(stripe -> stripe >= 0 && stripe < ContactSendLocks.STRIPES);
    }

    private List<Integer> locked() {
        List<Integer> all = new ArrayList<>(
                jdbc.queryForList("SELECT stripe FROM contact_send_locks ORDER BY stripe", Integer.class));
        all.removeAll(Set.copyOf(transaction.execute(status -> jdbc.queryForList(
                "SELECT stripe FROM contact_send_locks FOR UPDATE SKIP LOCKED", Integer.class))));
        return all;
    }

    private static Object awaited(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return null;
    }
}
