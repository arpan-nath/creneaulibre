package com.creneaulibre.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.matches;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.UserRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.security.TokenService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

/** Month edges and collisions; the seeded data itself is covered by DemoApiTest. */
@IntegrationTest
class DemoClinicSeederTest {

    private static final String ID = "0123abcd";

    @Autowired
    private DemoClinicSeeder seeder;

    @Autowired
    private ClinicRepository clinics;

    @Autowired
    private UserRepository users;

    @Autowired
    private ServiceRepository services;

    @Autowired
    private WaitlistEntryRepository entries;

    @Autowired
    private SlotRepository slots;

    @Autowired
    private SlotOfferRepository offers;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private DemoSessionCounter demoSessions;

    @Autowired
    private TokenService tokens;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TestData data;

    @BeforeEach
    @AfterEach
    void clear() {
        data.clear();
    }

    @ParameterizedTest
    @CsvSource({
            "2027-03-01T00:00:00Z,     2027-03-01T00:00:00Z, 2027-04-01T00:00:00Z",
            "2027-03-01T00:00:00.900Z, 2027-03-01T00:00:00Z, 2027-04-01T00:00:00Z",
            "2027-03-04T15:00:00Z,     2027-03-01T00:00:00Z, 2027-04-01T00:00:00Z",
            "2027-12-31T23:59:59.999Z, 2027-12-01T00:00:00Z, 2028-01-01T00:00:00Z"})
    void theClaimsStayWithinTheCurrentMonth(Instant now, Instant monthStart, Instant nextMonth) {
        DemoClinicSeeder seederAtNow = new DemoClinicSeeder(clinics, users, services, entries, slots, offers,
                passwordEncoder, demoSessions, Clock.fixed(now, ZoneOffset.UTC));

        Long clinicId = transaction.execute(status -> seederAtNow.create(ID).getClinic().getId());

        List<SlotOffer> claimed = offers.findAll();
        assertThat(claimed).hasSize(3).allSatisfy(offer -> {
            assertThat(offer.getStatus()).isEqualTo(OfferStatus.CLAIMED);
            assertThat(offer.getClaimedAt()).isBetween(monthStart, now);
            assertThat(offer.getClaimedAt()).isBetween(offer.getSentAt(), offer.getExpiresAt());
        });
        assertThat(offers.countSlotsClaimedBetween(clinicId, monthStart, nextMonth)).isEqualTo(3);
        assertThat(offers.sumPriceCentsOfSlotsClaimedBetween(clinicId, monthStart, nextMonth)).isEqualTo(40_000);
    }

    @Test
    void anIdAlreadyTakenLeavesNothingBehind() {
        seeder.create(ID);

        assertThatThrownBy(() -> seeder.create(ID)).isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("UPDATE clinics SET slug = 'autre'");
        // Only the email of the owner collides now, after the insertion of the clinic.
        assertThatThrownBy(() -> seeder.create(ID)).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(clinics.count()).isEqualTo(1);
        assertThat(services.count()).isEqualTo(3);
    }

    @Test
    void aCollisionIsRetriedWithAnotherId() {
        DemoClinicSeeder colliding = mock(DemoClinicSeeder.class);
        User owner = seeder.create(ID);
        when(colliding.create(matches("[0-9a-f]{8}")))
                .thenThrow(new DataIntegrityViolationException("slug")).thenReturn(owner);

        assertThat(authService(colliding).demo().clinicSlug()).isEqualTo("demo-" + ID);

        verify(colliding, times(2)).create(matches("[0-9a-f]{8}"));
    }

    @Test
    void givesUpAfterThreeCollisions() {
        DemoClinicSeeder colliding = mock(DemoClinicSeeder.class);
        when(colliding.create(matches("[0-9a-f]{8}"))).thenThrow(new DataIntegrityViolationException("slug"));

        assertThatThrownBy(() -> authService(colliding).demo()).isInstanceOf(DataIntegrityViolationException.class);

        verify(colliding, times(3)).create(matches("[0-9a-f]{8}"));
    }

    private AuthService authService(DemoClinicSeeder demoClinics) {
        return new AuthService(clinics, users, services, demoClinics, passwordEncoder, tokens, Clock.systemUTC(),
                new com.creneaulibre.backend.security.AdminAccounts(
                        new com.creneaulibre.backend.security.AdminProperties("", ""), users));
    }
}
