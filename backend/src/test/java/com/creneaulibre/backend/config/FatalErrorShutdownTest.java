package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.creneaulibre.backend.service.OfferExpirationService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;
import org.springframework.util.StringUtils;

/**
 * An Error shuts the application down, once. Only {@link RecordingExit} is called, so the JVM of the tests goes on. For a
 * sending thread, see SendingErrorShutdownTest; for a request, FatalErrorInRequestTest.
 */
@ExtendWith(OutputCaptureExtension.class)
@Timeout(60)
class FatalErrorShutdownTest {

    private static final String PATIENT = "Marie, +15145550199, marie@example.com";
    private static final String[] SECRETS = {"Refused", "Marie", "+15145550199", "marie@example.com"};

    /** Never reached. */
    private static final Duration HALT_TIMEOUT = Duration.ofMinutes(1);

    private final OfferExpirationService expiration = mock(OfferExpirationService.class);

    private Thread.UncaughtExceptionHandler initialHandler;

    @BeforeEach
    void keepTheHandlerOfTheJvm() {
        initialHandler = Thread.getDefaultUncaughtExceptionHandler();
    }

    @AfterEach
    void restoreTheHandlerOfTheJvm() {
        Thread.setDefaultUncaughtExceptionHandler(initialHandler);
    }

    /** The real task, its real scheduler, and a context that is really closed while that scheduler runs. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void anErrorInTheExpirationTaskShutsDown(boolean virtualThreads, CapturedOutput output) {
        RecordingExit exit = new RecordingExit(true);
        doThrow(new OutOfMemoryError("Refused: " + PATIENT)).when(expiration).expireDue();
        String errorStream = output.getErr();

        scheduling(exit, virtualThreads).run(context -> {
            exit.awaitCalls("close 1", "exit 1");
            assertThat(context.getSourceApplicationContext().isActive()).isFalse();
        });

        verify(expiration).expireDue();
        assertThat(output).contains("scheduled task", "java.lang.OutOfMemoryError", "\tat ").doesNotContain(SECRETS);
        assertThat(output.getErr()).as("standard error stream").isEqualTo(errorStream);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void anExceptionInTheExpirationTaskDoesNotShutDown(boolean virtualThreads, CapturedOutput output) {
        RecordingExit exit = new RecordingExit(false);
        doThrow(new IllegalStateException("Refused: " + PATIENT)).when(expiration).expireDue();

        scheduling(exit, virtualThreads).run(context ->
                // The second run starts once the first failure is handled.
                verify(expiration, timeout(10_000).atLeast(2)).expireDue());

        joinTheShutdownThreads();
        assertThat(exit.calls()).isEmpty();
        assertThat(output).contains("scheduled task", "java.lang.IllegalStateException").doesNotContain(SECRETS);
    }

    @Test
    void anUncaughtExceptionDoesNotShutDown(CapturedOutput output) {
        RecordingExit exit = new RecordingExit(false);

        application(exit).run(context -> {
            Thread thread = Thread.ofPlatform().start(() -> {
                throw new IllegalStateException("Refused: " + PATIENT);
            });
            assertThat(thread.join(Duration.ofSeconds(10))).isTrue();
        });

        joinTheShutdownThreads();
        assertThat(exit.calls()).isEmpty();
        assertThat(output).contains("Uncaught error", "java.lang.IllegalStateException").doesNotContain(SECRETS);
    }

    /** Through the default handler of the JVM. */
    @Test
    void severalConcurrentErrorsShutDownOnce(CapturedOutput output) {
        int threads = 16;
        int rounds = 5;
        String errorStream = output.getErr();

        for (int round = 0; round < rounds; round++) {
            RecordingExit exit = new RecordingExit(false);
            application(exit).run(context -> {
                CyclicBarrier together = new CyclicBarrier(threads);
                List<Thread> failing = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    failing.add(Thread.ofPlatform().start(() -> {
                        try {
                            together.await();
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                        throw new StackOverflowError("Refused: " + PATIENT);
                    }));
                }
                for (Thread thread : failing) {
                    assertThat(thread.join(Duration.ofSeconds(10))).isTrue();
                }
            });
            // All those that the errors above started, were there several of them.
            joinTheShutdownThreads();
            assertThat(exit.calls()).containsExactly("close 1", "exit 1");
        }

        // One shutdown, but no error is lost.
        assertThat(StringUtils.countOccurrencesOf(output.getAll(), "java.lang.StackOverflowError"))
                .isEqualTo(threads * rounds);
        assertThat(output).doesNotContain(SECRETS);
        assertThat(output.getErr()).as("standard error stream").isEqualTo(errorStream);
    }

    /**
     * A guard that reads then writes lets two errors through only if they are checked at the same instant: many rounds,
     * with the log off, since its lock would make the threads take turns.
     */
    @Test
    void theGuardIsAtomic() throws Exception {
        int threads = 4;
        int rounds = 20_000;
        AtomicInteger shutdowns = new AtomicInteger();
        FatalErrorShutdown[] applications = new FatalErrorShutdown[rounds];
        for (int round = 0; round < rounds; round++) {
            applications[round] = new FatalErrorShutdown(null, new RecordingExit(false), HALT_TIMEOUT) {
                @Override
                void start(Thread thread) {
                    if (thread.getName().equals(THREAD_NAME)) {
                        shutdowns.incrementAndGet();
                    }
                }
            };
        }
        StackOverflowError error = new StackOverflowError();
        error.setStackTrace(new StackTraceElement[0]);
        AtomicInteger arrived = new AtomicInteger();
        Logger logger = (Logger) LoggerFactory.getLogger(FatalErrorShutdown.class);
        Level initialLevel = logger.getLevel();
        logger.setLevel(Level.OFF);
        try {
            List<Thread> failing = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                failing.add(Thread.ofPlatform().start(() -> {
                    for (int round = 0; round < rounds; round++) {
                        arrived.incrementAndGet();
                        while (arrived.get() < threads * (round + 1)) {
                            Thread.onSpinWait();
                        }
                        applications[round].shutDown("Test", error);
                    }
                }));
            }
            for (Thread thread : failing) {
                assertThat(thread.join(Duration.ofSeconds(50))).isTrue();
            }
        } finally {
            logger.setLevel(initialLevel);
        }

        assertThat(shutdowns).hasValue(rounds);
    }

    /** The halt thread must not keep the JVM alive after a successful shutdown; the shutdown thread must. */
    @Test
    void theHaltThreadIsADaemonAndTheShutdownThreadIsNot() {
        List<Thread> started = new ArrayList<>();
        java.util.concurrent.atomic.AtomicReference<Thread> halting = new java.util.concurrent.atomic.AtomicReference<>();
        RecordingExit exit = new RecordingExit(false) {
            @Override
            public void halt(int code) {
                halting.set(Thread.currentThread());
                super.halt(code);
            }
        };

        new FatalErrorShutdown(mock(ApplicationContext.class), exit, Duration.ofMillis(100)) {
            @Override
            void start(Thread thread) {
                started.add(thread);
                super.start(thread);
            }
        }.shutDown("Test", new OutOfMemoryError("synthetic"));

        exit.awaitCalls("close 1", "exit 1", "halt 1");
        assertThat(started).extracting(Thread::getName).containsExactly("fatal-error-halt", FatalErrorShutdown.THREAD_NAME);
        assertThat(started.get(0).isDaemon()).as("halt thread is a daemon").isTrue();
        assertThat(started.get(1).isDaemon()).as("shutdown thread is a daemon").isFalse();
        assertThat(halting.get().isDaemon()).as("the thread that halts is a daemon").isTrue();
    }

    /** The thread that fails never waits for the shutdown, which may itself wait for that thread. */
    @Test
    void aShutdownThatHangsIsHaltedWithoutBlockingTheFailingThread() {
        CountDownLatch release = new CountDownLatch(1);
        List<Boolean> daemon = new ArrayList<>();
        RecordingExit exit = new RecordingExit(false) {
            @Override
            public void close(ApplicationContext context, int code) {
                super.close(context, code);
                daemon.add(Thread.currentThread().isDaemon());
                awaitQuietly(release);
            }
        };
        try {
            new FatalErrorShutdown(mock(ApplicationContext.class), exit, Duration.ofMillis(200))
                    .shutDown("Test", new StackOverflowError());

            exit.awaitCalls("close 1", "halt 1");
            assertThat(daemon).containsExactly(false);
        } finally {
            release.countDown();
        }
    }

    /** The exit waits for the shutdown hooks, which can hang too. */
    @Test
    void anExitThatHangsIsHalted() {
        CountDownLatch release = new CountDownLatch(1);
        RecordingExit exit = new RecordingExit(false) {
            @Override
            public void exit(int code) {
                super.exit(code);
                awaitQuietly(release);
            }
        };
        try {
            new FatalErrorShutdown(mock(ApplicationContext.class), exit, Duration.ofMillis(200))
                    .shutDown("Test", new StackOverflowError());

            exit.awaitCalls("close 1", "exit 1", "halt 1");
        } finally {
            release.countDown();
        }
    }

    /** For example when nothing reads the standard output any more: the halt must not depend on any log. */
    @Test
    void aLogThatBlocksForeverIsHalted() throws Exception {
        CountDownLatch logging = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AppenderBase<ILoggingEvent> blocking = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                logging.countDown();
                awaitQuietly(release);
            }
        };
        blocking.start();
        Logger logger = (Logger) LoggerFactory.getLogger(FatalErrorShutdown.class);
        logger.addAppender(blocking);
        RecordingExit exit = new RecordingExit(false);
        FatalErrorShutdown shutdown =
                new FatalErrorShutdown(mock(ApplicationContext.class), exit, Duration.ofMillis(200));
        Thread failing = Thread.ofPlatform().daemon(true).unstarted(
                () -> shutdown.shutDown("Test", new StackOverflowError()));
        try {
            failing.start();
            assertThat(logging.await(10, TimeUnit.SECONDS)).isTrue();

            exit.awaitCalls("halt 1");
            assertThat(failing.isAlive()).as("still blocked by the log").isTrue();
        } finally {
            release.countDown();
            logger.detachAppender(blocking);
            failing.join(Duration.ofSeconds(10));
            joinTheShutdownThreads();
        }
    }

    @Test
    void aContextThatCannotBeClosedDoesNotPreventTheExit(CapturedOutput output) {
        RecordingExit exit = new RecordingExit(false) {
            @Override
            public void close(ApplicationContext context, int code) {
                super.close(context, code);
                throw new NoClassDefFoundError("Refused: " + PATIENT);
            }
        };
        String errorStream = output.getErr();

        new FatalErrorShutdown(mock(ApplicationContext.class), exit, HALT_TIMEOUT)
                .shutDown("Test", new StackOverflowError());

        exit.awaitCalls("close 1", "exit 1");
        joinTheShutdownThreads();
        assertThat(output).contains("java.lang.NoClassDefFoundError").doesNotContain(SECRETS);
        assertThat(output.getErr()).isEqualTo(errorStream);
    }

    /** "Unable to create native thread" is an OutOfMemoryError: the shutdown then cannot have a thread either. */
    @Test
    void withoutAnyThreadLeftTheJvmIsHaltedAtOnce() {
        RecordingExit exit = new RecordingExit(false);
        FatalErrorShutdown shutdown = new FatalErrorShutdown(mock(ApplicationContext.class), exit, HALT_TIMEOUT) {
            @Override
            void start(Thread thread) {
                throw new OutOfMemoryError("unable to create native thread");
            }
        };

        shutdown.shutDown("Test", new OutOfMemoryError());

        assertThat(exit.calls()).containsExactly("halt 1");
    }

    private ApplicationContextRunner application(RecordingExit exit) {
        return new ApplicationContextRunner()
                .withBean(ApplicationExit.class, () -> exit)
                .withUserConfiguration(FatalErrorShutdown.class, UncaughtErrorConfig.class);
    }

    private ApplicationContextRunner scheduling(RecordingExit exit, boolean virtualThreads) {
        return application(exit)
                .withBean(OfferExpirationService.class, () -> expiration)
                .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
                .withUserConfiguration(ScheduledTaskErrorConfig.class, ExpirationSchedulingConfig.class)
                .withPropertyValues("app.expiration.interval=20ms",
                        "spring.threads.virtual.enabled=" + virtualThreads);
    }

    private static void joinTheShutdownThreads() {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.getName().equals(FatalErrorShutdown.THREAD_NAME)) {
                try {
                    assertThat(thread.join(Duration.ofSeconds(10))).isTrue();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
