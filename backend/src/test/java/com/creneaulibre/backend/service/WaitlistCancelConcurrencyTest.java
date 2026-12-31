package com.creneaulibre.backend.service;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.NotifyChannel;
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
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
class WaitlistCancelConcurrencyTest {

    private static final Logger log = LoggerFactory.getLogger(WaitlistCancelConcurrencyTest.class);
    private static final String OK = "OK";

    @Autowired
    private WaitlistService waitlist;

    @Autowired
    private SlotClaimService claims;

    @Autowired
    private SlotService slotService;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private TestData data;

    @Autowired
    private SlotRepository slots;

    @Autowired
    private SlotOfferRepository offers;

    @Autowired
    private WaitlistEntryRepository entries;

    @Autowired
    private JdbcTemplate jdbc;

    private ExecutorService pool;

    @BeforeEach
    void start() {
        data.clear();
        pool = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void stop() {
        pool.shutdownNow();
        data.clear();
    }

    /**
     * L'un des deux gagne entièrement ; le patient a aussi une offre sur un autre créneau. L'annulation, qui fait
     * plus de lectures avant son premier verrou, perdrait toujours : la réclamation part donc de plus en plus tard.
     */
    @RepeatedTest(50)
    void cancellingAnEntryWhileItsOfferIsClaimedIsAtomic(RepetitionInfo repetition) throws Exception {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer offer = data.pendingOffer(slot, "Marie");
        data.setEntryStatus(offer, WaitlistStatus.NOTIFIED);
        SlotOffer elsewhere = data.offer(data.anotherSlot(slot, SlotStatus.OPEN), offer.getWaitlistEntry(),
                OfferStatus.PENDING, NOW.plusSeconds(60));
        Long entryId = offer.getWaitlistEntry().getId();
        CyclicBarrier start = new CyclicBarrier(2);

        Future<String> claim = pool.submit(together(start, () -> {
            LockSupport.parkNanos(TimeUnit.MICROSECONDS.toNanos(100L * (repetition.getCurrentRepetition() - 1)));
            return claims.claim(offer.getToken());
        }));
        Future<String> cancel = pool.submit(together(start, () -> waitlist.cancel(slot.getClinic().getId(), entryId)));
        String claimOutcome = claim.get(30, TimeUnit.SECONDS);
        String cancelOutcome = cancel.get(30, TimeUnit.SECONDS);

        log.info("Issue de la réclamation : {}", claimOutcome);
        Slot finalSlot = slots.findById(slot.getId()).orElseThrow();
        if (claimOutcome.equals(OK)) {
            assertThat(cancelOutcome).isEqualTo("WAITLIST_ENTRY_INELIGIBLE");
            assertThat(finalSlot.getStatus()).isEqualTo(SlotStatus.CLAIMED);
            assertThat(finalSlot.getClaimedByEntry().getId()).isEqualTo(entryId);
            assertThat(statusOf(entryId)).isEqualTo(WaitlistStatus.CLAIMED);
            assertThat(statusOf(offer)).isEqualTo(OfferStatus.CLAIMED);
            assertThat(countDeletionLogs()).isZero();
        } else {
            assertThat(claimOutcome).isEqualTo(Reason.OFFER_EXPIRED.name());
            assertThat(cancelOutcome).isEqualTo(OK);
            assertThat(finalSlot.getStatus()).isEqualTo(SlotStatus.OPEN);
            assertThat(finalSlot.getClaimedByEntry()).isNull();
            assertThat(statusOf(entryId)).isEqualTo(WaitlistStatus.CANCELLED);
            assertThat(statusOf(offer)).isEqualTo(OfferStatus.EXPIRED);
            assertThat(statusOf(elsewhere)).isEqualTo(OfferStatus.EXPIRED);
            assertThat(countDeletionLogs()).isEqualTo(1);
        }
    }

    /** L'offre apparaît après que l'annulation a cherché les offres du patient, mais avant qu'elle ait son verrou. */
    @Test
    void anOfferCreatedWhileTheEntryIsBeingCancelledIsExpiredToo() throws Exception {
        Slot slot = data.slot(SlotStatus.BOOKED);
        WaitlistEntry entry = entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), "Marie",
                "patient@example.com", null, NotifyChannel.EMAIL, NOW));
        Long clinicId = slot.getClinic().getId();

        Future<String> cancel = transaction.execute(status -> {
            assertThat(slotService.cancel(clinicId, slot.getId()).offersSent()).isEqualTo(1);
            Future<String> waiting = pool.submit(() -> outcome(() -> waitlist.cancel(clinicId, entry.getId())));
            pause();
            assertThat(waiting).isNotDone();
            return waiting;
        });

        assertThat(cancel.get(30, TimeUnit.SECONDS)).isEqualTo(OK);
        assertThat(statusOf(entry.getId())).isEqualTo(WaitlistStatus.CANCELLED);
        assertThat(offers.findAll()).extracting(SlotOffer::getStatus).containsExactly(OfferStatus.EXPIRED);
        // Whatever the number of attempts.
        assertThat(countDeletionLogs()).isEqualTo(1);
    }

    private int countDeletionLogs() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE action = 'WAITLIST_ENTRY_DELETED'", Integer.class);
    }

    private static Callable<String> together(CyclicBarrier start, Callable<?> task) {
        return () -> {
            start.await(10, TimeUnit.SECONDS);
            return outcome(task);
        };
    }

    /** Toute erreur autre qu'un refus métier fait échouer le test. */
    private static String outcome(Callable<?> task) throws Exception {
        try {
            task.call();
            return OK;
        } catch (SlotClaimException e) {
            return e.getReason().name();
        } catch (ApiException e) {
            return e.getCode();
        }
    }

    private static void pause() {
        try {
            Thread.sleep(300);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private WaitlistStatus statusOf(Long entryId) {
        return entries.findById(entryId).orElseThrow().getStatus();
    }

    private OfferStatus statusOf(SlotOffer offer) {
        return offers.findById(offer.getId()).orElseThrow().getStatus();
    }
}
