package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.creneaulibre.backend.config.WrappedErrors;
import com.creneaulibre.backend.notification.HttpReply.State;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import java.io.IOException;
import java.net.ConnectException;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class CauseCycleTest {

    /** Fails instead of looping forever if a traversal does not stop at the cycle. */
    static class Link extends RuntimeException {
        Throwable next;
        int reads;

        Link() {
            super("synthetic");
        }

        @Override
        public synchronized Throwable getCause() {
            if (++reads > 100) {
                throw new AssertionError("The traversal of the causes did not stop at the cycle");
            }
            return next;
        }
    }

    static class ConnectionLink extends ConnectException {
        Throwable next;
        int reads;

        @Override
        public synchronized Throwable getCause() {
            if (++reads > 100) {
                throw new AssertionError("The traversal of the causes did not stop at the cycle");
            }
            return next;
        }
    }

    private static RuntimeException cycle() {
        Link first = new Link();
        Link second = new Link();
        first.next = second;
        second.next = first;
        return first;
    }

    private static HttpReply send(RuntimeException error) {
        RestClient client = RestClient.builder().requestFactory((url, method) -> {
            throw error;
        }).build();
        return NotificationHttp.send(client.post().uri("http://localhost/"), Channel.SMS, "Twilio");
    }

    @Test
    void wrappedErrorsStopAtACycle() {
        RuntimeException two = cycle();
        Link self = new Link();
        self.next = self;

        assertThat(catchThrowable(() -> WrappedErrors.throwIfError(new RuntimeException(self)))).isNull();
        assertThat(catchThrowable(() -> WrappedErrors.throwIfError(new RuntimeException(two)))).isNull();
        assertThat(WrappedErrors.causes(self)).containsExactly(self);
    }

    @Test
    void wrappedErrorsStillThrowAnErrorBeforeACycleOrAtTheEnd() {
        Link first = new Link();
        Link second = new Link();
        AssertionError error = new AssertionError("synthetic", first);
        first.next = second;
        second.next = error;
        assertThat(catchThrowable(() -> WrappedErrors.throwIfError(new RuntimeException(first)))).isSameAs(error);

        OutOfMemoryError last = new OutOfMemoryError("synthetic");
        RuntimeException chain = new RuntimeException(new IOException(new IllegalStateException(last)));
        assertThat(catchThrowable(() -> WrappedErrors.throwIfError(chain))).isSameAs(last);
    }

    @Test
    void notificationsStopAtACycleOfCauses() {
        assertThat(send(cycle()).state()).isEqualTo(State.NO_ANSWER);

        Link root = new Link();
        ConnectionLink connection = new ConnectionLink();
        root.next = connection;
        connection.next = root;
        assertThat(send(root).state()).isEqualTo(State.NOT_CONNECTED);
    }

    @Test
    void notificationsStillThrowAnErrorInsideACycle() {
        Link first = new Link();
        LinkageError error = new LinkageError("synthetic");
        error.initCause(first);
        first.next = error;

        assertThat(catchThrowable(() -> send(first))).isSameAs(error);
    }
}
