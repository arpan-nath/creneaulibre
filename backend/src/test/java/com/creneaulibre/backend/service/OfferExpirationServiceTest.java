package com.creneaulibre.backend.service;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistStatus;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class OfferExpirationServiceTest {

    @Autowired
    private OfferExpirationService service;

    @Autowired
    private SlotClaimService claims;

    @Autowired
    private SlotService slotService;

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
    void expiresOffersFromTheInstantTheyAreDue() {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer due = notifiedOffer(slot, "Marie", 0);
        SlotOffer valid = notifiedOffer(slot, "Paul", 1);

        service.expireDue();

        assertThat(statusOf(due)).isEqualTo(OfferStatus.EXPIRED);
        assertThat(entryStatusOf(due)).isEqualTo(WaitlistStatus.WAITING);
        assertThat(statusOf(valid)).isEqualTo(OfferStatus.PENDING);
        assertThat(entryStatusOf(valid)).isEqualTo(WaitlistStatus.NOTIFIED);
        assertThat(statusOf(slot)).isEqualTo(SlotStatus.OPEN);
    }

    @Test
    void expiresAnOpenSlotAndItsValidOffersFromTheInstantItStarts() {
        Slot started = data.slot(SlotStatus.OPEN, NOW);
        Slot upcoming = data.anotherSlot(started, SlotStatus.OPEN, NOW.plusSeconds(1));
        SlotOffer lost = notifiedOffer(started, "Marie", 600);
        SlotOffer valid = notifiedOffer(upcoming, "Paul", 600);

        service.expireDue();

        assertThat(statusOf(started)).isEqualTo(SlotStatus.EXPIRED);
        assertThat(statusOf(lost)).isEqualTo(OfferStatus.EXPIRED);
        assertThat(entryStatusOf(lost)).isEqualTo(WaitlistStatus.WAITING);
        assertThat(statusOf(upcoming)).isEqualTo(SlotStatus.OPEN);
        assertThat(statusOf(valid)).isEqualTo(OfferStatus.PENDING);
    }

    @Test
    void expiresAnOpenSlotWithoutOffers() {
        Slot slot = data.slot(SlotStatus.OPEN, NOW.minusSeconds(60));

        service.expireDue();

        assertThat(statusOf(slot)).isEqualTo(SlotStatus.EXPIRED);
    }

    @ParameterizedTest
    @EnumSource(value = SlotStatus.class, names = {"BOOKED", "CLAIMED"})
    void leavesOtherPastSlotsUntouched(SlotStatus status) {
        Slot slot = data.slot(status, NOW.minusSeconds(60));

        service.expireDue();

        assertThat(statusOf(slot)).isEqualTo(status);
    }

    @ParameterizedTest
    @EnumSource(value = OfferStatus.class, names = {"CLAIMED", "SUPERSEDED"})
    void neverOverwritesAUsedOffer(OfferStatus used) {
        Slot slot = data.slot(SlotStatus.CLAIMED, NOW.minusSeconds(60));
        SlotOffer offer = data.offer(slot, "Marie", used, NOW.minusSeconds(60));
        data.setEntryStatus(offer, WaitlistStatus.CLAIMED);

        service.expireDue();

        assertThat(statusOf(offer)).isEqualTo(used);
        assertThat(entryStatusOf(offer)).isEqualTo(WaitlistStatus.CLAIMED);
    }

    @Test
    void aPatientWithAnotherPendingOfferStaysNotified() {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer due = notifiedOffer(slot, "Marie", -60);
        SlotOffer elsewhere = data.offer(data.anotherSlot(slot, SlotStatus.OPEN), due.getWaitlistEntry(),
                OfferStatus.PENDING, NOW.plusSeconds(60));

        service.expireDue();

        assertThat(statusOf(due)).isEqualTo(OfferStatus.EXPIRED);
        assertThat(statusOf(elsewhere)).isEqualTo(OfferStatus.PENDING);
        assertThat(entryStatusOf(due)).isEqualTo(WaitlistStatus.NOTIFIED);
    }

    /** Inclut les entrées restées NOTIFIED avant la v1.2, dont aucune offre n'expire dans ce passage. */
    @Test
    void requeuesNotifiedEntriesWhoseOffersWereAlreadyClosed() {
        SlotOffer offer = data.offer(data.slot(SlotStatus.OPEN), "Marie", OfferStatus.SUPERSEDED, NOW);
        data.setEntryStatus(offer, WaitlistStatus.NOTIFIED);

        service.expireDue();

        assertThat(entryStatusOf(offer)).isEqualTo(WaitlistStatus.WAITING);
    }

    @ParameterizedTest
    @EnumSource(value = WaitlistStatus.class, names = {"CANCELLED", "CLAIMED"})
    void neverReopensAClosedEntry(WaitlistStatus closed) {
        SlotOffer offer = data.offer(data.slot(SlotStatus.OPEN), "Marie", OfferStatus.PENDING, NOW);
        data.setEntryStatus(offer, closed);

        service.expireDue();

        assertThat(statusOf(offer)).isEqualTo(OfferStatus.EXPIRED);
        assertThat(entryStatusOf(offer)).isEqualTo(closed);
    }

    /**
     * Deux passages du job, une réclamation et une annulation de créneau en parallèle, sur des patients communs :
     * aucune erreur (donc aucun interblocage) et la réclamation n'est jamais écrasée.
     */
    @RepeatedTest(20)
    void runsConcurrentlyWithClaimsAndCancellations() throws Exception {
        Slot claimed = data.slot(SlotStatus.OPEN);
        Slot started = data.anotherSlot(claimed, SlotStatus.OPEN, NOW);
        Slot booked = data.anotherSlot(claimed, SlotStatus.BOOKED);
        SlotOffer paulStarted = notifiedOffer(started, "Paul", 600);
        SlotOffer marieStarted = notifiedOffer(started, "Marie", 600);
        SlotOffer marie = data.offer(claimed, marieStarted.getWaitlistEntry(), OfferStatus.PENDING,
                NOW.plusSeconds(600));
        SlotOffer paul = data.offer(claimed, paulStarted.getWaitlistEntry(), OfferStatus.PENDING, NOW);

        runConcurrently(List.of(
                () -> {
                    service.expireDue();
                    return null;
                },
                () -> {
                    service.expireDue();
                    return null;
                },
                () -> claims.claim(marie.getToken()),
                () -> slotService.cancel(booked.getClinic().getId(), booked.getId())));

        assertThat(statusOf(claimed)).isEqualTo(SlotStatus.CLAIMED);
        assertThat(statusOf(marie)).isEqualTo(OfferStatus.CLAIMED);
        assertThat(entryStatusOf(marie)).isEqualTo(WaitlistStatus.CLAIMED);
        assertThat(statusOf(started)).isEqualTo(SlotStatus.EXPIRED);
        assertThat(statusOf(paul)).isIn(OfferStatus.EXPIRED, OfferStatus.SUPERSEDED);
        assertThat(statusOf(booked)).isEqualTo(SlotStatus.OPEN);
        // Paul n'est NOTIFIED que si l'annulation l'a trouvé déjà remis en attente.
        boolean offeredAgain = !offers.findEntryIdsWithPendingOffer(
                List.of(paul.getWaitlistEntry().getId())).isEmpty();
        assertThat(entryStatusOf(paul)).isEqualTo(offeredAgain ? WaitlistStatus.NOTIFIED : WaitlistStatus.WAITING);
    }

    private static void runConcurrently(List<Callable<Object>> tasks) throws Exception {
        CyclicBarrier start = new CyclicBarrier(tasks.size());
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return task.call();
                }));
            }
            for (Future<Object> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private SlotOffer notifiedOffer(Slot slot, String patientName, long expiresIn) {
        SlotOffer offer = data.offer(slot, patientName, OfferStatus.PENDING, NOW.plusSeconds(expiresIn));
        data.setEntryStatus(offer, WaitlistStatus.NOTIFIED);
        return offer;
    }

    private SlotStatus statusOf(Slot slot) {
        return slots.findById(slot.getId()).orElseThrow().getStatus();
    }

    private OfferStatus statusOf(SlotOffer offer) {
        return offers.findById(offer.getId()).orElseThrow().getStatus();
    }

    private WaitlistStatus entryStatusOf(SlotOffer offer) {
        return entries.findById(offer.getWaitlistEntry().getId()).orElseThrow().getStatus();
    }
}
