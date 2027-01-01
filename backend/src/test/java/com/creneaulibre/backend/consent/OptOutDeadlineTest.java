package com.creneaulibre.backend.consent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.creneaulibre.backend.consent.InboundOptOut.Type;
import java.sql.SQLTransientConnectionException;
import java.time.Clock;
import java.time.Duration;
import java.util.Random;
import org.hibernate.TransactionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

/**
 * The bound of the recording of an opt-out with short delays, whatever happens at each attempt and in any order.
 * StopUnderSaturationTest does it with the real delays and a real pool.
 */
@Timeout(10)
class OptOutDeadlineTest {

    private static final Duration TOTAL = Duration.ofMillis(1_200);
    private static final Duration CONNECTION_WAIT = Duration.ofMillis(400);
    /** For the scheduling of the threads. Less than a wait for a connection, which would be one too many. */
    private static final Duration SLACK = Duration.ofMillis(350);

    private final PlatformTransactionManager transactions = mock();
    private final JdbcTemplate jdbc = mock();
    private final InboundOptOuts inbox = new InboundOptOuts(jdbc, Clock.systemUTC(), transactions);

    /** Each attempt waits for a connection as long as it can, then fails in one of the ways worth another one. */
    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 4, 5, 6, 7, 8})
    void noSequenceOfFailuresExceedsTheDeadline(long seed) {
        Random random = new Random(seed);
        int[] conflicts = {0};
        when(transactions.getTransaction(any())).thenAnswer(call -> {
            Thread.sleep(CONNECTION_WAIT);
            if (random.nextBoolean()) {
                throw new CannotCreateTransactionException("x", new SQLTransientConnectionException("x"));
            }
            return new SimpleTransactionStatus();
        });
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(call -> {
            // Fewer than what ends the attempts by itself.
            if (random.nextBoolean() && conflicts[0]++ < 2) {
                throw new CannotAcquireLockException("x");
            }
            throw random.nextBoolean() ? new QueryTimeoutException("x")
                    : new JpaSystemException(new TransactionException("transaction timeout expired"));
        });
        long start = System.nanoTime();

        assertThatThrownBy(() -> inbox.recordSms(Type.STOP, "+15145550101", null,
                new OptOutDeadline(TOTAL, CONNECTION_WAIT))).isInstanceOf(OptOutTimeoutException.class);

        assertThat(Duration.ofNanos(System.nanoTime() - start))
                .as("several attempts, all within the deadline")
                .isBetween(CONNECTION_WAIT.multipliedBy(2), TOTAL.plus(SLACK));
    }

    /**
     * The search of the token of an unsubscribe link has taken the time of the request: the INSERT, even its first attempt,
     * must not wait for a connection in its turn.
     */
    @Test
    void aStepThatComesTooLateIsNotAttempted() throws Exception {
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        OptOutDeadline deadline = new OptOutDeadline(TOTAL, CONNECTION_WAIT);
        inbox.within(deadline, () -> "token found");
        Thread.sleep(TOTAL.minus(CONNECTION_WAIT).plusMillis(50));

        assertThatThrownBy(() -> inbox.recordUnsubscription(1L, 2L, "marie@example.com", deadline))
                .isInstanceOf(OptOutTimeoutException.class);

        verify(transactions, times(1)).getTransaction(any());
        verifyNoInteractions(jdbc);
    }

    /** The last attempt must still have the time to wait for a connection. */
    @Test
    void noAttemptStartsTooLateToGetAConnection() {
        assertThat(new OptOutDeadline(Duration.ofSeconds(10), Duration.ofSeconds(3))
                .allowsAnAttemptAfter(Duration.ofSeconds(6))).isTrue();
        assertThat(new OptOutDeadline(Duration.ofSeconds(10), Duration.ofSeconds(3))
                .allowsAnAttemptAfter(Duration.ofSeconds(7))).isFalse();
    }

    /** In whole seconds, and the connection may come at the last moment. Never 0, which means without any limit. */
    @Test
    void theStatementsOfAnAttemptEndOneSecondAfterTheDeadlineAtMost() {
        assertThat(new OptOutDeadline(Duration.ofMillis(10_500), Duration.ofSeconds(3)).statementSeconds()).isEqualTo(7);
        assertThat(new OptOutDeadline(Duration.ofSeconds(3), Duration.ofSeconds(3)).statementSeconds()).isEqualTo(1);
        assertThat(new OptOutDeadline(Duration.ZERO, Duration.ofSeconds(3)).statementSeconds()).isEqualTo(1);
    }
}
