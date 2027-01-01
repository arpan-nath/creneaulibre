package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.creneaulibre.backend.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.interceptor.MatchAlwaysTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * When the rollback fails as well, Spring logs the first exception itself: from TransactionTemplate, used by the consent
 * gate and the opt-outs, or from the interceptor of @Transactional. With the configuration of the application.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class RollbackFailureLogTest {

    private static final String SECRET = "zephira.quintelon@example.test";

    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final Runnable failing = () -> {
        throw new IllegalStateException("Refused: " + SECRET, new IllegalArgumentException(SECRET));
    };

    @Test
    void aTransactionTemplateLogsNoMessage(CapturedOutput output) {
        assertLoggedWithoutMessages(output, () ->
                new TransactionTemplate(transactions).executeWithoutResult(status -> failing.run()));
    }

    @Test
    void aTransactionalMethodLogsNoMessage(CapturedOutput output) {
        ProxyFactory proxy = new ProxyFactory(failing);
        proxy.addAdvice(new TransactionInterceptor(
                (TransactionManager) transactions, new MatchAlwaysTransactionAttributeSource()));

        assertLoggedWithoutMessages(output, (Runnable) proxy.getProxy());
    }

    private void assertLoggedWithoutMessages(CapturedOutput output, Runnable transaction) {
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        doThrow(new TransactionSystemException("Connection lost")).when(transactions).rollback(any());

        assertThatThrownBy(transaction::run).isInstanceOf(TransactionSystemException.class);

        assertThat(output).contains("Application exception overridden by rollback exception",
                        "java.lang.IllegalStateException", "Caused by: java.lang.IllegalArgumentException", "\tat ")
                .doesNotContain(SECRET);
    }
}
