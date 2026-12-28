package com.creneaulibre.backend.service;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.domain.WaitlistStatus;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.service.SlotClaimException.Reason;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Volontairement sans @Transactional : chaque réclamation valide sa propre transaction. */
@IntegrationTest
class SlotClaimServiceTest {

    private static final int THREADS = 16;
    private static final String SUCCESS = "SUCCESS";

    @Autowired
    private SlotClaimService service;

    @Autowired
    private TestData data;

    @Autowired
    private SlotRepository slots;

    @Autowired
    private SlotOfferRepository offers;

    @Autowired
    private WaitlistEntryRepository entries;

    @BeforeEach
    @AfterEach
    void clear() {
        data.clear();
    }

    @Test
    void claimsTheSlotAndSupersedesOtherPendingOffers() {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer winner = data.pendingOffer(slot, "Marie");
        SlotOffer other = data.pendingOffer(slot, "Paul");
        SlotOffer expired = data.offer(slot, "Luc", OfferStatus.EXPIRED, NOW.minusSeconds(1));

        SlotClaimResult result = service.claim(winner.getToken());

        assertThat(result).isEqualTo(new SlotClaimResult(
                slot.getId(), TestData.STARTS_AT, "Clinique Rosemont", null, null));
        assertSlotClaimedBy(slot, winner);
        SlotOffer claimed = reload(winner);
        assertThat(claimed.getStatus()).isEqualTo(OfferStatus.CLAIMED);
        assertThat(claimed.getClaimedAt()).isEqualTo(NOW);
        assertThat(entryOf(winner).getStatus()).isEqualTo(WaitlistStatus.CLAIMED);
        assertThat(reload(other).getStatus()).isEqualTo(OfferStatus.SUPERSEDED);
        assertThat(entryOf(other).getStatus()).isEqualTo(WaitlistStatus.WAITING);
        assertThat(reload(expired).getStatus()).isEqualTo(OfferStatus.EXPIRED);
    }

    @Test
    void leavesOffersOfOtherSlotsUntouched() {
        Slot slot = data.slot(SlotStatus.OPEN);
        Slot otherSlot = slots.save(new Slot(slot.getClinic(), slot.getService(), "Dr. Roy",
                slot.getStartsAt(), slot.getEndsAt(), SlotStatus.OPEN));
        SlotOffer winner = data.pendingOffer(slot, "Marie");
        SlotOffer unrelated = data.pendingOffer(otherSlot, "Paul");

        service.claim(winner.getToken());

        assertThat(reload(unrelated).getStatus()).isEqualTo(OfferStatus.PENDING);
        assertThat(reload(otherSlot).getStatus()).isEqualTo(SlotStatus.OPEN);
    }

    @Test
    void rejectsASecondClaimAndKeepsTheFirst() {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer winner = data.pendingOffer(slot, "Marie");
        SlotOffer loser = data.pendingOffer(slot, "Paul");
        service.claim(winner.getToken());
        long versionAfterClaim = reload(slot).getVersion();

        assertRefused(loser.getToken(), Reason.SLOT_ALREADY_CLAIMED);
        assertRefused(winner.getToken(), Reason.SLOT_ALREADY_CLAIMED);

        assertSlotClaimedBy(slot, winner);
        assertThat(reload(slot).getVersion()).isEqualTo(versionAfterClaim);
        assertThat(reload(loser).getStatus()).isEqualTo(OfferStatus.SUPERSEDED);
        assertThat(entryOf(loser).getStatus()).isEqualTo(WaitlistStatus.WAITING);
    }

    @Test
    void rejectsAnOfferFromTheInstantItExpires() {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer offer = data.offer(slot, "Marie", OfferStatus.PENDING, NOW);

        assertRefused(offer.getToken(), Reason.OFFER_EXPIRED);

        assertThat(reload(slot).getStatus()).isEqualTo(SlotStatus.OPEN);
        assertThat(reload(slot).getClaimedByEntry()).isNull();
    }

    @Test
    void rejectsAnOfferMarkedExpired() {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer offer = data.offer(slot, "Marie", OfferStatus.EXPIRED, NOW.plusSeconds(60));

        assertRefused(offer.getToken(), Reason.OFFER_EXPIRED);

        assertThat(reload(slot).getStatus()).isEqualTo(SlotStatus.OPEN);
    }

    @Test
    void rejectsAnUnknownToken() {
        assertRefused(TestData.newToken(), Reason.OFFER_NOT_FOUND);
    }

    @ParameterizedTest
    @EnumSource(value = SlotStatus.class, names = "OPEN", mode = EnumSource.Mode.EXCLUDE)
    void rejectsASlotThatIsNotOpen(SlotStatus status) {
        Slot slot = data.slot(status);
        SlotOffer offer = data.pendingOffer(slot, "Marie");

        assertRefused(offer.getToken(), Reason.SLOT_ALREADY_CLAIMED);

        assertThat(reload(slot).getStatus()).isEqualTo(status);
        assertThat(reload(offer).getStatus()).isEqualTo(OfferStatus.PENDING);
    }

    @ParameterizedTest
    @EnumSource(value = OfferStatus.class, names = {"CLAIMED", "SUPERSEDED"})
    void rejectsAnAlreadyUsedOfferEvenIfTheSlotIsOpen(OfferStatus status) {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer offer = data.offer(slot, "Marie", status, NOW.plusSeconds(60));

        assertRefused(offer.getToken(), Reason.SLOT_ALREADY_CLAIMED);

        assertThat(reload(slot).getStatus()).isEqualTo(SlotStatus.OPEN);
    }

    // Priorité stricte des contrôles (contrat v1.1, section 6) : cas où deux conditions sont vraies à la fois.

    @ParameterizedTest
    @EnumSource(value = OfferStatus.class, names = {"CLAIMED", "SUPERSEDED"})
    void aUsedOfferIsAlreadyClaimedEvenOnceExpired(OfferStatus status) {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer offer = data.offer(slot, "Marie", status, NOW.minusSeconds(60));

        assertRefused(offer.getToken(), Reason.SLOT_ALREADY_CLAIMED);
    }

    @ParameterizedTest
    @EnumSource(value = OfferStatus.class, names = {"PENDING", "EXPIRED"})
    void anExpiredOfferOnAClaimedSlotIsAlreadyClaimed(OfferStatus status) {
        Slot slot = data.slot(SlotStatus.CLAIMED);
        SlotOffer offer = data.offer(slot, "Marie", status, NOW.minusSeconds(60));

        assertRefused(offer.getToken(), Reason.SLOT_ALREADY_CLAIMED);
    }

    @Test
    void aClaimedSlotThatHasStartedIsAlreadyClaimed() {
        Slot slot = data.slot(SlotStatus.CLAIMED, NOW.minusSeconds(60));
        SlotOffer offer = data.pendingOffer(slot, "Marie");

        assertRefused(offer.getToken(), Reason.SLOT_ALREADY_CLAIMED);
    }

    @ParameterizedTest
    @EnumSource(value = WaitlistStatus.class, names = {"CANCELLED", "CLAIMED"})
    void aClaimedSlotPrevailsOverAnIneligibleEntry(WaitlistStatus entryStatus) {
        Slot slot = data.slot(SlotStatus.CLAIMED);
        SlotOffer offer = data.pendingOffer(slot, "Marie");
        data.setEntryStatus(offer, entryStatus);

        assertRefused(offer.getToken(), Reason.SLOT_ALREADY_CLAIMED);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 3600})
    void rejectsAValidOfferFromTheInstantTheSlotStarts(long secondsSinceStart) {
        Slot slot = data.slot(SlotStatus.OPEN, NOW.minusSeconds(secondsSinceStart));
        SlotOffer offer = data.pendingOffer(slot, "Marie");

        assertRefused(offer.getToken(), Reason.OFFER_EXPIRED);

        assertThat(reload(slot).getStatus()).isEqualTo(SlotStatus.OPEN);
    }

    @Test
    void acceptsAClaimUntilTheLastSecond() {
        Slot slot = data.slot(SlotStatus.OPEN, NOW.plusSeconds(1));
        SlotOffer offer = data.offer(slot, "Marie", OfferStatus.PENDING, NOW.plusSeconds(1));

        service.claim(offer.getToken());

        assertSlotClaimedBy(slot, offer);
    }

    @ParameterizedTest
    @EnumSource(value = WaitlistStatus.class, names = {"CANCELLED", "CLAIMED"})
    void expirationPrevailsOverAnIneligibleEntry(WaitlistStatus entryStatus) {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer offer = data.offer(slot, "Marie", OfferStatus.PENDING, NOW.minusSeconds(60));
        data.setEntryStatus(offer, entryStatus);

        assertRefused(offer.getToken(), Reason.OFFER_EXPIRED);
    }

    @ParameterizedTest
    @EnumSource(value = WaitlistStatus.class, names = {"CANCELLED", "CLAIMED"})
    void rejectsAValidOfferWhoseEntryIsIneligible(WaitlistStatus entryStatus) {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer offer = data.pendingOffer(slot, "Marie");
        data.setEntryStatus(offer, entryStatus);

        assertRefused(offer.getToken(), Reason.WAITLIST_ENTRY_INELIGIBLE);

        assertThat(reload(slot).getStatus()).isEqualTo(SlotStatus.OPEN);
        assertThat(reload(slot).getClaimedByEntry()).isNull();
        assertThat(reload(offer).getStatus()).isEqualTo(OfferStatus.PENDING);
        assertThat(entryOf(offer).getStatus()).isEqualTo(entryStatus);
    }

    @Test
    void aNotifiedEntryCanClaim() {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer offer = data.pendingOffer(slot, "Marie");
        data.setEntryStatus(offer, WaitlistStatus.NOTIFIED);

        service.claim(offer.getToken());

        assertSlotClaimedBy(slot, offer);
        assertThat(entryOf(offer).getStatus()).isEqualTo(WaitlistStatus.CLAIMED);
    }

    // Ré-éligibilité (contrat v1.2, section 6)

    @Test
    void aNotifiedPatientWhoLosesTheirOnlyOfferIsWaitingAgain() {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer winner = notifiedOffer(slot, "Marie");
        SlotOffer loser = notifiedOffer(slot, "Paul");

        service.claim(winner.getToken());

        assertThat(reload(loser).getStatus()).isEqualTo(OfferStatus.SUPERSEDED);
        assertThat(entryOf(loser).getStatus()).isEqualTo(WaitlistStatus.WAITING);
        assertThat(entryOf(winner).getStatus()).isEqualTo(WaitlistStatus.CLAIMED);
    }

    @Test
    void aPatientWithAPendingOfferElsewhereStaysNotified() {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer winner = notifiedOffer(slot, "Marie");
        SlotOffer loser = notifiedOffer(slot, "Paul");
        SlotOffer elsewhere = data.offer(data.anotherSlot(slot, SlotStatus.OPEN), loser.getWaitlistEntry(),
                OfferStatus.PENDING, NOW.plusSeconds(60));

        service.claim(winner.getToken());

        assertThat(reload(loser).getStatus()).isEqualTo(OfferStatus.SUPERSEDED);
        assertThat(reload(elsewhere).getStatus()).isEqualTo(OfferStatus.PENDING);
        assertThat(entryOf(loser).getStatus()).isEqualTo(WaitlistStatus.NOTIFIED);
    }

    @ParameterizedTest
    @EnumSource(value = OfferStatus.class, names = "PENDING", mode = EnumSource.Mode.EXCLUDE)
    void aClosedOfferElsewhereDoesNotKeepThePatientNotified(OfferStatus closed) {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer winner = notifiedOffer(slot, "Marie");
        SlotOffer loser = notifiedOffer(slot, "Paul");
        data.offer(data.anotherSlot(slot, SlotStatus.OPEN), loser.getWaitlistEntry(), closed, NOW.plusSeconds(60));

        service.claim(winner.getToken());

        assertThat(entryOf(loser).getStatus()).isEqualTo(WaitlistStatus.WAITING);
    }

    @ParameterizedTest
    @EnumSource(value = WaitlistStatus.class, names = {"CANCELLED", "CLAIMED"})
    void losingAnOfferNeverReopensAClosedEntry(WaitlistStatus closed) {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer winner = notifiedOffer(slot, "Marie");
        SlotOffer loser = data.pendingOffer(slot, "Paul");
        data.setEntryStatus(loser, closed);

        service.claim(winner.getToken());

        assertThat(reload(loser).getStatus()).isEqualTo(OfferStatus.SUPERSEDED);
        assertThat(entryOf(loser).getStatus()).isEqualTo(closed);
    }

    /**
     * Deux créneaux réclamés en même temps par deux patients qui ont chacun une offre sur les deux : sans ordre
     * global sur les entrées, chaque transaction attendrait l'autre. Le troisième patient perd ses deux offres.
     */
    @RepeatedTest(20)
    void claimsOnTwoSlotsSharingTheirPatientsDoNotDeadlock() throws Exception {
        Slot first = data.slot(SlotStatus.OPEN);
        Slot second = data.anotherSlot(first, SlotStatus.OPEN);
        SlotOffer marie = notifiedOffer(first, "Marie");
        SlotOffer paul = notifiedOffer(first, "Paul");
        SlotOffer luc = notifiedOffer(first, "Luc");
        data.offer(second, marie.getWaitlistEntry(), OfferStatus.PENDING, NOW.plusSeconds(60));
        SlotOffer paulOnSecond = data.offer(second, paul.getWaitlistEntry(), OfferStatus.PENDING, NOW.plusSeconds(60));
        data.offer(second, luc.getWaitlistEntry(), OfferStatus.PENDING, NOW.plusSeconds(60));

        List<String> outcomes = claimConcurrently(List.of(marie.getToken(), paulOnSecond.getToken()));

        assertThat(outcomes).containsOnly(SUCCESS);
        assertSlotClaimedBy(first, marie);
        assertSlotClaimedBy(second, paulOnSecond);
        assertThat(entryOf(marie).getStatus()).isEqualTo(WaitlistStatus.CLAIMED);
        assertThat(entryOf(paul).getStatus()).isEqualTo(WaitlistStatus.CLAIMED);
        assertThat(entryOf(luc).getStatus()).isEqualTo(WaitlistStatus.WAITING);
    }

    private SlotOffer notifiedOffer(Slot slot, String patientName) {
        SlotOffer offer = data.pendingOffer(slot, patientName);
        data.setEntryStatus(offer, WaitlistStatus.NOTIFIED);
        return offer;
    }

    @RepeatedTest(10)
    void onlyOneOfManyConcurrentPatientsWins() throws Exception {
        Slot slot = data.slot(SlotStatus.OPEN);
        List<SlotOffer> candidates = IntStream.range(0, THREADS)
                .mapToObj(i -> data.pendingOffer(slot, "Patient " + i))
                .toList();

        List<String> outcomes = claimConcurrently(candidates.stream().map(SlotOffer::getToken).toList());

        assertExactlyOneSuccess(outcomes);
        SlotOffer winner = candidates.get(outcomes.indexOf(SUCCESS));
        assertSlotClaimedBy(slot, winner);
        assertThat(candidates).allSatisfy(offer -> {
            boolean won = offer == winner;
            assertThat(reload(offer).getStatus()).isEqualTo(won ? OfferStatus.CLAIMED : OfferStatus.SUPERSEDED);
            assertThat(entryOf(offer).getStatus()).isEqualTo(won ? WaitlistStatus.CLAIMED : WaitlistStatus.WAITING);
        });
    }

    @RepeatedTest(10)
    void theSameTokenClickedConcurrentlyWinsOnce() throws Exception {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer offer = data.pendingOffer(slot, "Marie");

        List<String> outcomes = claimConcurrently(
                IntStream.range(0, THREADS).mapToObj(i -> offer.getToken()).toList());

        assertExactlyOneSuccess(outcomes);
        assertSlotClaimedBy(slot, offer);
        assertThat(reload(slot).getVersion()).isEqualTo(1);
    }

    /** Une réclamation par thread, toutes libérées ensemble ; toute erreur inattendue fait échouer le test. */
    private List<String> claimConcurrently(List<String> tokens) throws Exception {
        CyclicBarrier start = new CyclicBarrier(tokens.size());
        ExecutorService pool = Executors.newFixedThreadPool(tokens.size());
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (String token : tokens) {
                futures.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        service.claim(token);
                        return SUCCESS;
                    } catch (SlotClaimException e) {
                        return e.getReason().name();
                    }
                }));
            }
            List<String> outcomes = new ArrayList<>();
            for (Future<String> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private void assertExactlyOneSuccess(List<String> outcomes) {
        assertThat(outcomes).filteredOn(SUCCESS::equals).hasSize(1);
        assertThat(outcomes).filteredOn(Reason.SLOT_ALREADY_CLAIMED.name()::equals).hasSize(THREADS - 1);
    }

    private void assertRefused(String token, Reason reason) {
        assertThatThrownBy(() -> service.claim(token))
                .isInstanceOfSatisfying(SlotClaimException.class,
                        e -> assertThat(e.getReason()).isEqualTo(reason));
    }

    private void assertSlotClaimedBy(Slot slot, SlotOffer offer) {
        Slot saved = reload(slot);
        assertThat(saved.getStatus()).isEqualTo(SlotStatus.CLAIMED);
        assertThat(saved.getClaimedByEntry().getId()).isEqualTo(offer.getWaitlistEntry().getId());
    }

    private Slot reload(Slot slot) {
        return slots.findById(slot.getId()).orElseThrow();
    }

    private SlotOffer reload(SlotOffer offer) {
        return offers.findById(offer.getId()).orElseThrow();
    }

    private WaitlistEntry entryOf(SlotOffer offer) {
        return entries.findById(offer.getWaitlistEntry().getId()).orElseThrow();
    }
}
