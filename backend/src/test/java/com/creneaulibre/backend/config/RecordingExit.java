package com.creneaulibre.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

/** Records the calls, such as "exit 1", and never ends the JVM of the tests. */
public class RecordingExit implements ApplicationExit {

    /**
     * For every context of the whole application, which would not start without it. The context is not closed either: it
     * is cached, and shared with other tests.
     */
    @TestConfiguration
    public static class Config {

        @Bean
        ApplicationExit applicationExit() {
            return new RecordingExit(false);
        }
    }

    private final List<String> calls = new CopyOnWriteArrayList<>();
    private final boolean closesTheContext;

    /** @param closesTheContext for real, as in production; only for a context that belongs to the test */
    public RecordingExit(boolean closesTheContext) {
        this.closesTheContext = closesTheContext;
    }

    @Override
    public void close(ApplicationContext context, int code) {
        calls.add("close " + code);
        if (closesTheContext) {
            ApplicationExit.super.close(context, code);
        }
    }

    @Override
    public void exit(int code) {
        calls.add("exit " + code);
    }

    @Override
    public void halt(int code) {
        calls.add("halt " + code);
    }

    public List<String> calls() {
        return calls;
    }

    /** Waits until these calls, and no other, were made. */
    public void awaitCalls(String... expected) {
        // By default, Awaitility replaces the default handler of the JVM, UncaughtErrorConfig, while it waits.
        await().dontCatchUncaughtExceptions().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(calls).containsExactly(expected));
    }
}
