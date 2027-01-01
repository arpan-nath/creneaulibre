package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.DoubleSupplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class RetryBackoffTest {

    /** A Friday. */
    private static final Instant NOW = Instant.parse("2027-01-15T12:00:00Z");
    private static final Instant FAR = NOW.plus(Duration.ofDays(1));
    private static final Duration OFFER_VALIDITY = Duration.ofMinutes(30);

    /** The random value that leaves the delays as they are. */
    private static final DoubleSupplier NO_JITTER = () -> 0.5;
    private static final DoubleSupplier LONGEST = () -> Math.nextDown(1.0);

    @Test
    void theDelayDoublesAfterEachAttempt() {
        assertThat(IntStream.rangeClosed(1, 4).mapToObj(attempts -> delay(NO_JITTER, attempts, null)))
                .containsExactly(Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofSeconds(120),
                        Duration.ofSeconds(240));
    }

    @Test
    void theDelayIsCappedWhateverTheNumberOfAttempts() {
        RetryProperties many = retry(1000, 0);
        for (int attempts : List.of(5, 40, 64, 65, 999)) {
            assertThat(new RetryBackoff(many, NO_JITTER).nextAttempt(attempts, null, NOW, FAR))
                    .contains(NOW.plus(Duration.ofMinutes(5)));
        }
    }

    @Test
    void theJitterIsBounded() {
        assertThat(delay(() -> 0, 1, null)).isEqualTo(Duration.ofMillis(22_500).plusMillis(500));
        assertThat(delay(LONGEST, 1, null)).isEqualTo(Duration.ofSeconds(38));
        for (int i = 0; i < 1000; i++) {
            assertThat(delay(Math::random, 3, null)).isBetween(Duration.ofSeconds(90), Duration.ofSeconds(150));
        }
        assertThat(IntStream.range(0, 100).mapToObj(i -> delay(Math::random, 4, null)).distinct().count())
                .as("different delays").isGreaterThan(10);
    }

    @Test
    void givesUpAfterTheLastAttempt() {
        RetryBackoff backoff = new RetryBackoff(retry(5, 0.25), NO_JITTER);

        assertThat(backoff.nextAttempt(4, null, NOW, FAR)).isPresent();
        assertThat(backoff.nextAttempt(5, null, NOW, FAR)).isEmpty();
        assertThat(backoff.nextAttempt(6, "1", NOW, FAR)).isEmpty();
    }

    /** With the default values, the longest jitter, and the slowest provider and scheduler at each attempt. */
    @ParameterizedTest
    @CsvSource({"'', 12", "300, 23"})
    void theLastAttemptComesWellBeforeTheEndOfTheOffer(String retryAfter, int minutes) {
        RetryBackoff backoff = new RetryBackoff(retry(5, 0.25), LONGEST);
        Duration slowness = Duration.ofSeconds(7 + 15);
        Instant attempt = NOW;
        for (int attempts = 1; attempts < 5; attempts++) {
            attempt = backoff.nextAttempt(attempts, retryAfter, attempt.plus(slowness), NOW.plus(OFFER_VALIDITY))
                    .orElseThrow();
        }
        assertThat(Duration.between(NOW, attempt)).isLessThan(Duration.ofMinutes(minutes));
    }

    /** It is a minimum: a short one does not cancel the exponential growth. */
    @ParameterizedTest
    @CsvSource({"100, 100", "' 100 ', 100", "300, 300", "301, 300", "99999999999999999999999, 300", "0, 30", "5, 30",
            "'Fri, 15 Jan 2027 12:02:00 GMT', 120", "'Fri, 15 Jan 2027 13:00:00 GMT', 300",
            "'Fri, 15 Jan 2027 11:00:00 GMT', 30"})
    void waitsAsLongAsTheProviderAsksWithinTheLimit(String retryAfter, int seconds) {
        assertThat(delay(NO_JITTER, 1, retryAfter)).isEqualTo(Duration.ofSeconds(seconds));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "-5", "1.5", "soon", "2027-01-15T12:02:00Z", "Fri, 99 Jan 2027 12:02:00 GMT"})
    void ignoresAnUnreadableRetryAfter(String retryAfter) {
        assertThat(delay(NO_JITTER, 1, retryAfter)).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void neverSchedulesAnAttemptAtOrAfterTheDeadline() {
        RetryBackoff backoff = new RetryBackoff(retry(5, 0), NO_JITTER);

        assertThat(backoff.nextAttempt(1, null, NOW, NOW.plusSeconds(31))).contains(NOW.plusSeconds(30));
        assertThat(backoff.nextAttempt(1, null, NOW, NOW.plusSeconds(30))).isEmpty();
        assertThat(backoff.nextAttempt(1, "120", NOW, NOW.plusSeconds(120))).isEmpty();
    }

    /** The columns have a precision of one second: rounding down would come before the end of a Retry-After. */
    @Test
    void roundsUpToTheSecond() {
        assertThat(new RetryBackoff(retry(5, 0), NO_JITTER).nextAttempt(1, null, NOW.plusMillis(1), FAR))
                .contains(NOW.plusSeconds(31));
    }

    @Test
    void refusesInvalidSettings() {
        Duration second = Duration.ofSeconds(1);
        List<Runnable> invalid = List.of(
                () -> new RetryProperties(0, second, second, 0, second, second),
                () -> new RetryProperties(1, Duration.ZERO, second, 0, second, second),
                () -> new RetryProperties(1, second, Duration.ofMillis(1), 0, second, second),
                () -> new RetryProperties(1, second, second, 1, second, second),
                () -> new RetryProperties(1, second, second, -0.1, second, second),
                () -> new RetryProperties(1, second, second, Double.NaN, second, second),
                () -> new RetryProperties(1, second, second, 0, Duration.ZERO, second),
                () -> new RetryProperties(1, second, second, 0, second, Duration.ofSeconds(-1)));
        assertThat(invalid).allSatisfy(settings -> assertThatThrownBy(settings::run)
                .isInstanceOf(IllegalArgumentException.class).hasMessageStartingWith("app.notification.retry."));
    }

    private static Duration delay(DoubleSupplier random, int attempts, String retryAfter) {
        return Duration.between(NOW, new RetryBackoff(retry(5, 0.25), random)
                .nextAttempt(attempts, retryAfter, NOW, FAR).orElseThrow());
    }

    private static RetryProperties retry(int maxAttempts, double jitter) {
        return new RetryProperties(maxAttempts, Duration.ofSeconds(30), Duration.ofMinutes(5), jitter,
                Duration.ofSeconds(60), Duration.ofMinutes(5));
    }
}
