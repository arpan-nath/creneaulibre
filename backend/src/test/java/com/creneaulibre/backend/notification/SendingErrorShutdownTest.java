package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.creneaulibre.backend.config.ApplicationExit;
import com.creneaulibre.backend.config.FatalErrorShutdown;
import com.creneaulibre.backend.config.RecordingExit;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** In a thread of the real notification executor, with the default handler that the application installs. */
@ExtendWith(OutputCaptureExtension.class)
@Timeout(60)
class SendingErrorShutdownTest {

    private static final String[] SECRETS = {"Refused", "Marie", "+15145550199", "/claim/abc"};

    private static final OfferNotification NOTIFICATION = new OfferNotification(
            Channel.SMS, "+15145550199", "http://localhost:3000/claim/abc", "Marie", "Clinique Rosemont",
            "Nettoyage dentaire", Instant.parse("2027-01-15T14:30:00Z"), Instant.parse("2027-01-15T12:30:00Z"),
            7L, null, null);

    private Thread.UncaughtExceptionHandler initialHandler;

    @BeforeEach
    void keepTheHandlerOfTheJvm() {
        initialHandler = Thread.getDefaultUncaughtExceptionHandler();
    }

    @AfterEach
    void restoreTheHandlerOfTheJvm() {
        Thread.setDefaultUncaughtExceptionHandler(initialHandler);
    }

    /** The context is really closed, including the executor whose thread failed. */
    @Test
    void anErrorInASendingThreadShutsDown(CapturedOutput output) throws Exception {
        RecordingExit exit = new RecordingExit(true);
        String errorStream = output.getErr();

        application(exit).run(context -> {
            send(context.getBean(FatalErrorShutdown.class), context.getBean(ThreadPoolTaskExecutor.class),
                    notification -> {
                        throw new NoClassDefFoundError("Refused: Marie, +15145550199, http://localhost:3000/claim/abc");
                    });

            // Less than the 20 seconds for which the executor waits for its threads.
            exit.awaitCalls("close 1", "exit 1");
            assertThat(context.getSourceApplicationContext().isActive()).isFalse();
        });

        assertThat(output).contains("Uncaught error", "java.lang.NoClassDefFoundError", "OfferNotificationListener.send")
                .doesNotContain(SECRETS);
        assertThat(output.getErr()).as("standard error stream").isEqualTo(errorStream);
    }

    @Test
    void anExceptionInASendingThreadDoesNotShutDown(CapturedOutput output) throws Exception {
        RecordingExit exit = new RecordingExit(false);

        application(exit).run(context -> {
            ThreadPoolTaskExecutor executor = context.getBean(ThreadPoolTaskExecutor.class);
            send(context.getBean(FatalErrorShutdown.class), executor, notification -> {
                throw new IllegalStateException("Refused: Marie, +15145550199");
            });
            // A single thread of the pool has worked so far; the failure is handled once it is idle again.
            await().dontCatchUncaughtExceptions().atMost(Duration.ofSeconds(10)).until(() ->
                    executor.getThreadPoolExecutor().getCompletedTaskCount() == 1);
        });

        assertThat(exit.calls()).isEmpty();
        assertThat(output).contains("Échec d'envoi SMS", "java.lang.IllegalStateException").doesNotContain(SECRETS);
    }

    private static void send(FatalErrorShutdown fatalErrors, ThreadPoolTaskExecutor executor, NotificationSender sender) {
        new OfferNotificationListener(OpenConsentGate.to(sender), executor, fatalErrors)
                .onOffersCreated(new OffersCreatedEvent(List.of(NOTIFICATION)));
    }

    private static ApplicationContextRunner application(RecordingExit exit) throws ClassNotFoundException {
        return new ApplicationContextRunner()
                .withBean(ApplicationExit.class, () -> exit)
                .withBean(ThreadPoolTaskExecutor.class, () -> new NotificationConfig().notificationExecutor())
                // The second one is not visible from here.
                .withUserConfiguration(FatalErrorShutdown.class,
                        Class.forName("com.creneaulibre.backend.config.UncaughtErrorConfig"));
    }
}
