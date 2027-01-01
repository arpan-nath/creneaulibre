package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.config.FatalErrorShutdown;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.util.StringUtils;

/**
 * The default handler of the JVM, as the application installs it (UncaughtErrorConfig). Without it, the JVM prints the
 * error with its message on the standard error stream. It also shuts
 * the application down (SendingErrorShutdownTest); here the exit is a fake, so only the thread that throws dies.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class UncaughtErrorLogTest {

    private static final String[] SECRETS = {"Marie", "+15145550199", "/claim/abc"};

    private static final OfferNotification NOTIFICATION = new OfferNotification(
            Channel.SMS, "+15145550199", "http://localhost:3000/claim/abc", "Marie", "Clinique Rosemont",
            "Nettoyage dentaire", Instant.parse("2027-01-15T14:30:00Z"), Instant.parse("2027-01-15T12:30:00Z"),
            7L, null, null);

    /** The one of the application, with its real threads. */
    @Autowired
    private ThreadPoolTaskExecutor notificationExecutor;

    @Autowired
    private FatalErrorShutdown fatalErrors;

    /** Any thread, whoever creates it. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void anErrorThatNobodyCatchesIsLoggedWithoutItsMessages(boolean virtual, CapturedOutput output) throws Exception {
        String errorStream = output.getErr();

        Thread thread = (virtual ? Thread.ofVirtual() : Thread.ofPlatform()).start(() -> {
            throw patientError();
        });

        assertThat(thread.join(Duration.ofSeconds(10))).isTrue();
        assertLoggedOnceWithoutMessages(output, errorStream);
    }

    @Test
    @Timeout(30)
    void anErrorOfTheSenderIsLoggedOnceAndKillsOnlyItsThread(CapturedOutput output) throws Exception {
        String errorStream = output.getErr();
        AtomicInteger calls = new AtomicInteger();
        List<Thread> threads = new CopyOnWriteArrayList<>();
        CountDownLatch sent = new CountDownLatch(1);
        OfferNotificationListener listener = new OfferNotificationListener(OpenConsentGate.to(notification -> {
            if (calls.incrementAndGet() == 1) {
                threads.add(Thread.currentThread());
                throw patientError();
            }
            sent.countDown();
        }), notificationExecutor, fatalErrors);

        listener.onOffersCreated(new OffersCreatedEvent(List.of(NOTIFICATION, NOTIFICATION)));

        // Already submitted: another thread of the pool sends it.
        assertThat(sent.await(10, TimeUnit.SECONDS)).isTrue();
        assertThat(threads).hasSize(1);
        // The error was not swallowed on the way: it ended the thread, once the handler was done.
        assertThat(threads.getFirst().join(Duration.ofSeconds(10))).isTrue();
        assertLoggedOnceWithoutMessages(output, errorStream);
        assertThat(output).contains("OfferNotificationListener.send");
    }

    private static Error patientError() {
        return new NoClassDefFoundError("Refused: Marie, +15145550199, http://localhost:3000/claim/abc");
    }

    private static void assertLoggedOnceWithoutMessages(CapturedOutput output, String errorStream) {
        assertThat(output.getErr()).as("standard error stream").isEqualTo(errorStream);
        assertThat(output).contains("ERROR", "Uncaught error", "\tat ").doesNotContain(SECRETS);
        assertThat(StringUtils.countOccurrencesOf(output.getAll(), "java.lang.NoClassDefFoundError")).isEqualTo(1);
    }
}
