package com.creneaulibre.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.dto.AdminStatsResponse.FillByCancellation;
import com.creneaulibre.backend.dto.AdminStatsResponse.FillByHour;
import com.creneaulibre.backend.dto.AdminStatsResponse.FillByLeadTime;
import com.creneaulibre.backend.service.FillByCancellationCalculator.Cancellation;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Hour of the cancellation in the time zone of its clinic, and lead time until the appointment. */
class FillByCancellationCalculatorTest {

    private static final String TORONTO = "America/Toronto";

    private static Cancellation at(String cancelledAt, Duration lead, boolean filled, String zone) {
        Instant cancelled = Instant.parse(cancelledAt);
        return new Cancellation(cancelled, cancelled.plus(lead), filled, zone);
    }

    private static FillByHour hour(FillByCancellation stats, int hour) {
        return stats.byHour().get(hour);
    }

    private static FillByLeadTime bucket(FillByCancellation stats, String bucket) {
        return stats.byLeadTime().stream().filter(b -> b.bucket().equals(bucket)).findFirst().orElseThrow();
    }

    @Test
    void theHourIsThatOfTheClinicInWinterAndInSummer() {
        FillByCancellation stats = FillByCancellationCalculator.compute("7d", List.of(
                at("2027-01-10T04:30:00Z", Duration.ofHours(5), false, TORONTO),
                at("2027-07-10T03:30:00Z", Duration.ofHours(5), true, TORONTO)));

        assertThat(hour(stats, 23).cancelled()).isEqualTo(2);
        assertThat(hour(stats, 23).filled()).isEqualTo(1);
        assertThat(hour(stats, 23).fillRatePct()).isEqualTo(50.0);
    }

    @Test
    void theLastMinuteOfTheDayAndMidnightAreDifferentHours() {
        FillByCancellation stats = FillByCancellationCalculator.compute("7d", List.of(
                at("2027-01-11T04:59:59Z", Duration.ofHours(5), false, TORONTO),
                at("2027-01-11T05:00:00Z", Duration.ofHours(5), false, TORONTO)));

        assertThat(hour(stats, 23).cancelled()).isEqualTo(1);
        assertThat(hour(stats, 0).cancelled()).isEqualTo(1);
    }

    @Test
    void theHourFollowsTheSpringChangeOfTime() {
        // 2027-03-14 in America/Toronto: 01:59 EST, then 03:00 EDT.
        FillByCancellation stats = FillByCancellationCalculator.compute("7d", List.of(
                at("2027-03-14T06:59:00Z", Duration.ofHours(5), false, TORONTO),
                at("2027-03-14T07:00:00Z", Duration.ofHours(5), false, TORONTO)));

        assertThat(hour(stats, 1).cancelled()).isEqualTo(1);
        assertThat(hour(stats, 2).cancelled()).isZero();
        assertThat(hour(stats, 3).cancelled()).isEqualTo(1);
    }

    @Test
    void bothPassagesOfTheRepeatedHourOfTheAutumnAreTheSameHour() {
        // 2027-11-07 in America/Toronto: 01:30 EDT, then 01:30 EST.
        FillByCancellation stats = FillByCancellationCalculator.compute("7d", List.of(
                at("2027-11-07T05:30:00Z", Duration.ofHours(5), true, TORONTO),
                at("2027-11-07T06:30:00Z", Duration.ofHours(5), false, TORONTO)));

        assertThat(hour(stats, 1).cancelled()).isEqualTo(2);
        assertThat(hour(stats, 1).filled()).isEqualTo(1);
    }

    @Test
    void aClinicInAnotherTimeZoneUsesItsOwnHour() {
        FillByCancellation stats = FillByCancellationCalculator.compute("7d", List.of(
                at("2027-01-11T05:30:00Z", Duration.ofHours(5), false, TORONTO),
                at("2027-01-11T05:30:00Z", Duration.ofHours(5), false, "America/Vancouver")));

        assertThat(hour(stats, 0).cancelled()).isEqualTo(1);
        // Since November 2026, British Columbia stays at UTC-7 all year: 22:30 the day before.
        assertThat(hour(stats, 22).cancelled()).isEqualTo(1);
    }

    @Test
    void anUnknownTimeZoneFallsBackToToronto() {
        FillByCancellation stats = FillByCancellationCalculator.compute("7d", List.of(
                at("2027-01-11T05:30:00Z", Duration.ofHours(5), false, "Not/AZone"),
                at("2027-01-11T05:30:00Z", Duration.ofHours(5), false, null)));

        assertThat(hour(stats, 0).cancelled()).isEqualTo(2);
    }

    @Test
    void theLeadTimeBoundsBelongToTheUpperBucket() {
        FillByCancellation stats = FillByCancellationCalculator.compute("7d", List.of(
                at("2027-01-10T15:00:00Z", Duration.ofHours(2).minusSeconds(1), false, TORONTO),
                at("2027-01-10T15:00:00Z", Duration.ofHours(2), true, TORONTO),
                at("2027-01-10T15:00:00Z", Duration.ofHours(6).minusSeconds(1), false, TORONTO),
                at("2027-01-10T15:00:00Z", Duration.ofHours(6), false, TORONTO),
                at("2027-01-10T15:00:00Z", Duration.ofHours(24).minusSeconds(1), false, TORONTO),
                at("2027-01-10T15:00:00Z", Duration.ofHours(24), true, TORONTO)));

        assertThat(stats.byLeadTime()).extracting(FillByLeadTime::bucket)
                .containsExactly("LT_2H", "H2_6", "H6_24", "GE_24H");
        assertThat(bucket(stats, "LT_2H").cancelled()).isEqualTo(1);
        assertThat(bucket(stats, "H2_6").cancelled()).isEqualTo(2);
        assertThat(bucket(stats, "H2_6").filled()).isEqualTo(1);
        assertThat(bucket(stats, "H6_24").cancelled()).isEqualTo(2);
        assertThat(bucket(stats, "GE_24H").cancelled()).isEqualTo(1);
        assertThat(bucket(stats, "GE_24H").filled()).isEqualTo(1);
    }

    @Test
    void theTargetRateOnlyCountsTheCancellationsAtLeastTwoHoursAhead() {
        FillByCancellation stats = FillByCancellationCalculator.compute("30d", List.of(
                at("2027-01-10T15:00:00Z", Duration.ofMinutes(30), true, TORONTO),
                at("2027-01-10T15:00:00Z", Duration.ofHours(2), true, TORONTO),
                at("2027-01-10T15:00:00Z", Duration.ofHours(8), false, TORONTO),
                at("2027-01-10T15:00:00Z", Duration.ofHours(30), false, TORONTO)));

        assertThat(stats.window()).isEqualTo("30d");
        assertThat(stats.totalCancelled()).isEqualTo(4);
        assertThat(stats.filled()).isEqualTo(2);
        assertThat(stats.unfilled()).isEqualTo(2);
        assertThat(stats.fillRatePct()).isEqualTo(50.0);
        assertThat(stats.fillRateGe2hPct()).isEqualTo(33.3);
    }

    @Test
    void aCancellationAtOrAfterTheStartOfTheAppointmentIsNotCounted() {
        FillByCancellation stats = FillByCancellationCalculator.compute("7d", List.of(
                at("2027-01-10T15:00:00Z", Duration.ZERO, true, TORONTO),
                at("2027-01-10T15:00:00Z", Duration.ofMinutes(-10), false, TORONTO)));

        assertThat(stats.totalCancelled()).isZero();
    }

    @Test
    void withoutAnyCancellationEveryRateIsNullAndAllTheBucketsAreThere() {
        FillByCancellation stats = FillByCancellationCalculator.compute("7d", List.of());

        assertThat(stats.totalCancelled()).isZero();
        assertThat(stats.fillRatePct()).isNull();
        assertThat(stats.fillRateGe2hPct()).isNull();
        assertThat(stats.byHour()).hasSize(24);
        assertThat(stats.byHour()).extracting(FillByHour::hour).containsExactly(
                0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23);
        assertThat(stats.byHour()).allSatisfy(h -> {
            assertThat(h.cancelled()).isZero();
            assertThat(h.fillRatePct()).isNull();
        });
        assertThat(stats.byLeadTime()).hasSize(4).allSatisfy(b -> assertThat(b.fillRatePct()).isNull());
    }

    @Test
    void theTargetRateIsNullWhenEveryCancellationIsLessThanTwoHoursAhead() {
        FillByCancellation stats = FillByCancellationCalculator.compute("7d", List.of(
                at("2027-01-10T15:00:00Z", Duration.ofMinutes(30), true, TORONTO)));

        assertThat(stats.fillRatePct()).isEqualTo(100.0);
        assertThat(stats.fillRateGe2hPct()).isNull();
    }
}
