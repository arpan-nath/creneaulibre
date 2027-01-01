package com.creneaulibre.backend.web;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

import com.creneaulibre.backend.service.SlotClaimService;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.CannotCreateTransactionException;

/** Only an exhausted pool is answered as 503 SERVICE_BUSY. PoolTimeoutTest does that one with a real pool. */
class ConnectionErrorApiTest extends ApiTestSupport {

    private static final String POOL_TIMEOUT =
            "HikariPool-1 - Connection is not available, request timed out after 3000ms (total=%d, active=%d, idle=0, waiting=0)";

    @MockitoSpyBean
    private SlotClaimService claims;

    static Stream<SQLException> anotherConnectionErrorIsUnexpected() {
        return Stream.of(new SQLNonTransientConnectionException("Connection refused"),
                new SQLTransientConnectionException("Communications link failure"),
                // The pool could not open any connection.
                new SQLTransientConnectionException(POOL_TIMEOUT.formatted(0, 0), "08S01",
                        new SQLNonTransientConnectionException("Connection refused")));
    }

    @ParameterizedTest
    @MethodSource
    void anotherConnectionErrorIsUnexpected(SQLException cause) throws Exception {
        claimFails(cause);

        postAs(null, "/api/public/offers/abc/claim", null).andExpect(error(500, "INTERNAL_ERROR"))
                .andExpect(header().doesNotExist("Retry-After"));
    }

    @Test
    void anExhaustedPoolIsBusy() throws Exception {
        claimFails(new SQLTransientConnectionException(POOL_TIMEOUT.formatted(18, 18)));

        postAs(null, "/api/public/offers/abc/claim", null).andExpect(error(503, "SERVICE_BUSY"))
                .andExpect(header().string("Retry-After", "2"));
    }

    private void claimFails(SQLException cause) {
        doThrow(new CannotCreateTransactionException("x", cause)).when(claims).claim(anyString());
    }
}
