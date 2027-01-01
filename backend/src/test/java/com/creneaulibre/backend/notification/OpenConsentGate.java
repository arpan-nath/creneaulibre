package com.creneaulibre.backend.notification;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

/**
 * For the tests of what happens around the gate, without any database: every message reaches the provider, and what the
 * provider throws comes back as is. The real gate is covered by ConsentNotificationGuardTest and CancelNotificationTest.
 */
final class OpenConsentGate {

    private OpenConsentGate() {
    }

    static ConsentGatedNotificationSender to(NotificationSender provider) {
        ConsentGatedNotificationSender gate = mock();
        doAnswer(invocation -> {
            provider.send(invocation.getArgument(0));
            return null;
        }).when(gate).send(any());
        return gate;
    }
}
