package com.creneaulibre.backend.consent;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.creneaulibre.backend.consent.InboundOptOut.Type;
import java.sql.SQLTransientConnectionException;
import java.sql.SQLTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.util.stream.Stream;
import org.hibernate.TransactionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** Which failures an opt-out survives, without any database; StopUnderSaturationTest does it with a real pool. */
class OptOutRetryTest {

    private final PlatformTransactionManager transactions = mock();
    private final JdbcTemplate jdbc = mock();
    private final InboundOptOuts inbox = new InboundOptOuts(jdbc, Clock.systemUTC(), transactions);

    static Stream<RuntimeException> withoutConnection() {
        SQLTransientConnectionException timeout = new SQLTransientConnectionException("request timed out");
        return Stream.of(new CannotCreateTransactionException("x", timeout),
                new CannotGetJdbcConnectionException("x", timeout), new DataAccessResourceFailureException("x", timeout),
                new JpaSystemException(new IllegalStateException("x", timeout)));
    }

    @ParameterizedTest
    @MethodSource
    void withoutConnection(RuntimeException failure) {
        when(transactions.getTransaction(any())).thenThrow(failure).thenReturn(new SimpleTransactionStatus());

        inbox.recordSms(Type.STOP, "+15145550101", null);

        verify(transactions, times(2)).getTransaction(any());
        verify(jdbc).update(anyString(), any(Object[].class));
    }

    /** Hibernate refuses the next statement once the timeout of the transaction is over; the driver cancels the current one. */
    static Stream<RuntimeException> aTimeoutAtTheDeadlineIsAnsweredAsBusy() {
        return Stream.of(new JpaSystemException(new TransactionException("transaction timeout expired")),
                new JpaSystemException(new IllegalStateException("x", new SQLTimeoutException("x"))),
                new TransactionTimedOutException("x"), new QueryTimeoutException("x"));
    }

    @ParameterizedTest
    @MethodSource
    void aTimeoutAtTheDeadlineIsAnsweredAsBusy(RuntimeException failure) {
        when(transactions.getTransaction(any())).thenThrow(failure);

        assertThatThrownBy(() -> stopWithAShortDeadline()).isInstanceOf(OptOutTimeoutException.class);
    }

    /** GlobalExceptionHandler would answer 409 to the last conflict, as if the request were wrong. */
    @Test
    void theLastConflictIsAnsweredAsBusy() {
        when(transactions.getTransaction(any())).thenThrow(new CannotAcquireLockException("x"));

        assertThatThrownBy(() -> stopWithAShortDeadline()).isInstanceOf(OptOutTimeoutException.class);

        verify(transactions, times(5)).getTransaction(any());
    }

    /** It would fail again in the same way. */
    @Test
    void anotherFailureIsNotRetried() {
        IllegalStateException failure = new IllegalStateException("x");
        doThrow(failure).when(transactions).getTransaction(any());

        assertThatThrownBy(() -> inbox.recordSms(Type.STOP, "+15145550101", null)).isSameAs(failure);

        verify(transactions).getTransaction(any());
    }

    /** Spring wraps it when a transaction begins: it must still shut the application down. */
    @Test
    void anErrorIsNeitherRetriedNorSwallowed() {
        Error error = new LinkageError("planted");
        doThrow(new CannotCreateTransactionException("x", error)).when(transactions).getTransaction(any());

        assertThatThrownBy(() -> inbox.recordSms(Type.STOP, "+15145550101", null)).isSameAs(error);

        verify(transactions).getTransaction(any());
    }

    private void stopWithAShortDeadline() {
        inbox.recordSms(Type.STOP, "+15145550101", null,
                new OptOutDeadline(Duration.ofMillis(300), Duration.ZERO));
    }
}
