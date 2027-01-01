package com.creneaulibre.backend.notification;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.util.function.LongConsumer;

/**
 * For the tests of what happens around the dispatcher, without any database: every message is dispatched, and what the
 * given code throws comes back as is. The real one is covered by NotificationRetryTest and CancelNotificationTest.
 */
final class StubDispatcher {

    private StubDispatcher() {
    }

    static NotificationDispatcher to(LongConsumer sending) {
        NotificationDispatcher dispatcher = mock();
        doAnswer(invocation -> {
            sending.accept(invocation.getArgument(0));
            return null;
        }).when(dispatcher).dispatch(anyLong());
        return dispatcher;
    }
}
