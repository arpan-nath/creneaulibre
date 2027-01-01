package com.creneaulibre.backend.consent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.sql.SQLTransientConnectionException;
import java.time.Clock;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** Which failures an opt-out survives, without any database; StopUnderSaturationTest does it with a real pool. */
class OptOutRetryTest {

    private final PlatformTransactionManager transactions = mock();
    private final WaitlistEntryRepository entries = mock();
    private final ContactOptOuts optOuts =
            new ContactOptOuts(entries, mock(), Clock.systemUTC(), transactions, mock(), mock(), mock());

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

        assertThat(optOuts.optOutSms("+15145550101", OptOutSource.TWILIO_WEBHOOK)).isZero();

        verify(transactions, times(2)).getTransaction(any());
        verify(entries).findPhones(any());
    }

    /** It would fail again in the same way. */
    @Test
    void anotherFailureIsNotRetried() {
        IllegalStateException failure = new IllegalStateException("x");
        doThrow(failure).when(transactions).getTransaction(any());

        assertThatThrownBy(() -> optOuts.optOutSms("+15145550101", OptOutSource.TWILIO_WEBHOOK)).isSameAs(failure);

        verify(transactions).getTransaction(any());
    }

    /** Spring wraps it when a transaction begins: it must still shut the application down. */
    @Test
    void anErrorIsNeitherRetriedNorSwallowed() {
        Error error = new LinkageError("planted");
        doThrow(new CannotCreateTransactionException("x", error)).when(transactions).getTransaction(any());

        assertThatThrownBy(() -> optOuts.optOutSms("+15145550101", OptOutSource.TWILIO_WEBHOOK)).isSameAs(error);

        verify(transactions).getTransaction(any());
    }
}
