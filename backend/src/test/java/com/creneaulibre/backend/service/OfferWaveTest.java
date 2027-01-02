package com.creneaulibre.backend.service;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Service;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.domain.WaitlistStatus;
import com.creneaulibre.backend.notification.DeliveryResult;
import com.creneaulibre.backend.notification.NotificationSender;
import com.creneaulibre.backend.notification.OfferNotification;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.support.TransactionTemplate;

/** Cascading waves: an OPEN slot whose offers all expired is offered to the next waiting patients. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class OfferWaveTest {

    private static final List<OfferNotification> SENT = new CopyOnWriteArrayList<>();

    @TestBean
    private NotificationSender sender;

    /** Synchronous, so that the absence of a send can be checked without waiting. */
    @TestBean(name = "notificationExecutor")
    private TaskExecutor executor;

    static NotificationSender sender() {
        return notification -> {
            SENT.add(notification);
            return DeliveryResult.sent();
        };
    }

    static TaskExecutor executor() {
        return new SyncTaskExecutor();
    }

    @Autowired
    private OfferExpirationService service;

    @Autowired
    private SlotService slotService;

    @Autowired
    private SlotClaimService claims;

    @Autowired
    private WaitlistService waitlist;

    @Autowired
    private TestData data;

    @Autowired
    private ClinicRepository clinics;

    @Autowired
    private ServiceRepository services;

    @Autowired
    private SlotRepository slots;

    @Autowired
    private SlotOfferRepository offers;

    @Autowired
    private WaitlistEntryRepository entries;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void clear() {
        data.clear();
        SENT.clear();
    }

    @Test
    void theNextPatientsAreOfferedTheSlotOnceTheFirstWaveExpired() {
        Slot slot = data.slot(SlotStatus.BOOKED);
        waiting(slot, "A1", 100);
        waiting(slot, "A2", 99);
        waiting(slot, "A3", 98);
        slotService.cancel(slot.getClinic().getId(), slot.getId());
        // Created out of order: the order is the one of created_at, then of the id.
        waiting(slot, "B4", 10);
        waiting(slot, "B2", 20);
        waiting(slot, "B3", 20);
        waiting(slot, "B1", 30);
        SENT.clear();

        service.expireDue();
        assertThat(offeredTo(slot)).containsExactly("A1", "A2", "A3");

        expireOffersOf(slot);
        service.expireDue();

        assertThat(offeredTo(slot)).containsExactly("A1", "A2", "A3", "B1", "B2", "B3");
        assertThat(pendingFor(slot)).containsExactly("B1", "B2", "B3");
        assertThat(patientsWith(WaitlistStatus.WAITING)).containsExactlyInAnyOrder("A1", "A2", "A3", "B4");
        assertThat(patientsWith(WaitlistStatus.NOTIFIED)).containsExactlyInAnyOrder("B1", "B2", "B3");
        assertThat(SENT).extracting(OfferNotification::patientName).containsExactly("B1", "B2", "B3");
        assertThat(slots.findById(slot.getId()).orElseThrow().getStatus()).isEqualTo(SlotStatus.OPEN);

        List<SlotOffer> wave = offersOf(slot).subList(3, 6);
        assertThat(wave).allSatisfy(offer -> {
            assertThat(offer.getExpiresAt()).isEqualTo(NOW.plusSeconds(30 * 60));
            assertThat(offer.getSentAt()).isEqualTo(NOW);
            assertThat(offer.getToken()).matches("[0-9a-f]{64}");
        });
        assertThat(wave).extracting(SlotOffer::getToken).doesNotHaveDuplicates();
        assertThat(SENT.getFirst().claimUrl()).endsWith("/claim/" + wave.getFirst().getToken());
    }

    @Test
    void wavesFollowEachOtherUntilNobodyIsLeft() {
        Slot slot = slotWithExpiredOffer();
        for (int i = 1; i <= 4; i++) {
            waiting(slot, "P" + i, 10 - i);
        }

        service.expireDue();
        assertThat(pendingFor(slot)).containsExactly("P1", "P2", "P3");
        // Nothing more as long as these offers are valid.
        service.expireDue();
        assertThat(offeredTo(slot)).hasSize(4);

        expireOffersOf(slot);
        service.expireDue();
        assertThat(pendingFor(slot)).containsExactly("P4");

        expireOffersOf(slot);
        service.expireDue();
        service.expireDue();
        assertThat(offeredTo(slot)).containsExactly("Marie", "P1", "P2", "P3", "P4");
        assertThat(pendingFor(slot)).isEmpty();
        assertThat(patientsWith(WaitlistStatus.WAITING)).hasSize(5);
        assertThat(SENT).hasSize(4);
    }

    @ParameterizedTest
    @EnumSource(value = OfferStatus.class, names = {"EXPIRED", "SUPERSEDED"})
    void aPatientIsNeverOfferedTheSameSlotTwice(OfferStatus closed) {
        Slot slot = data.slot(SlotStatus.OPEN);
        data.offer(slot, "Marie", closed, NOW.minusSeconds(60));

        service.expireDue();

        assertThat(offeredTo(slot)).containsExactly("Marie");
        assertThat(SENT).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = SlotStatus.class, names = "OPEN", mode = EnumSource.Mode.EXCLUDE)
    void noWaveUnlessTheSlotIsOpen(SlotStatus status) {
        Slot slot = data.slot(status);
        data.offer(slot, "Marie", OfferStatus.PENDING, NOW);
        waiting(slot, "Paul", 1);

        service.expireDue();

        assertThat(offeredTo(slot)).containsExactly("Marie");
        assertThat(SENT).isEmpty();
    }

    @Test
    void noWaveOnceTheSlotHasStarted() {
        Slot started = data.slot(SlotStatus.OPEN, NOW);
        data.offer(started, "Marie", OfferStatus.PENDING, NOW);
        waiting(started, "Paul", 1);

        service.expireDue();

        assertThat(offeredTo(started)).containsExactly("Marie");
        assertThat(slots.findById(started.getId()).orElseThrow().getStatus()).isEqualTo(SlotStatus.EXPIRED);
    }

    @Test
    void noWaveWhileAnOfferIsStillValid() {
        Slot slot = slotWithExpiredOffer();
        data.offer(slot, "Luc", OfferStatus.PENDING, NOW.plusSeconds(1));
        waiting(slot, "Paul", 1);

        service.expireDue();

        assertThat(offeredTo(slot)).containsExactly("Marie", "Luc");
    }

    /** Such a slot was not freed by a cancellation, like the OPEN slots of the demo data. */
    @Test
    void noWaveForASlotThatWasNeverOffered() {
        Slot slot = data.slot(SlotStatus.OPEN);
        waiting(slot, "Paul", 1);

        service.expireDue();

        assertThat(offeredTo(slot)).isEmpty();
    }

    @Test
    void aPatientWhoJoinsLaterIsOfferedTheSlot() {
        Slot slot = slotWithExpiredOffer();
        service.expireDue();
        assertThat(pendingFor(slot)).isEmpty();
        waiting(slot, "Paul", 0);

        service.expireDue();

        assertThat(pendingFor(slot)).containsExactly("Paul");
    }

    @Test
    void cancellingTheLastOfferedPatientTriggersAWave() {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer last = data.pendingOffer(slot, "Marie");
        data.setEntryStatus(last, WaitlistStatus.NOTIFIED);
        waiting(slot, "Paul", 1);
        waitlist.cancel(slot.getClinic().getId(), last.getWaitlistEntry().getId());

        service.expireDue();

        assertThat(pendingFor(slot)).containsExactly("Paul");
        // The name of a removed entry is erased (issue #27): the entry itself is checked.
        assertThat(entries.findById(last.getWaitlistEntry().getId()).orElseThrow().getStatus())
                .isEqualTo(WaitlistStatus.CANCELLED);
    }

    @Test
    void onlyPatientsWaitingForTheSameServiceOfTheSameClinicAreSelected() {
        Slot slot = slotWithExpiredOffer();
        Clinic clinic = slot.getClinic();
        waiting(clinic, services.save(new Service(clinic, "Orthodontie", 30)), "Autre service", 50);
        Clinic other = clinics.save(new Clinic("Clinique Laurier", "laurier", "admin@laurier.ca"));
        waiting(other, services.save(new Service(other, "Nettoyage dentaire", 30)), "Autre clinique", 50);
        for (WaitlistStatus status : List.of(WaitlistStatus.CANCELLED, WaitlistStatus.CLAIMED)) {
            WaitlistEntry closed = waiting(slot, status.name(), 50);
            jdbc.update("UPDATE waitlist_entries SET status = ? WHERE id = ?", status.name(), closed.getId());
        }
        waiting(slot, "Paul", 1);

        service.expireDue();

        assertThat(pendingFor(slot)).containsExactly("Paul");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM slot_offers", Integer.class)).isEqualTo(2);
    }

    /** As with cancellations, a patient has only one wave at a time, and loses no turn when requeued by the run. */
    @Test
    void severalSlotsShareThePatientsWithoutOverlap() {
        Slot first = data.slot(SlotStatus.OPEN);
        Slot second = data.anotherSlot(first, SlotStatus.OPEN);
        SlotOffer marie = data.offer(first, "Marie", OfferStatus.PENDING, NOW);
        data.setEntryStatus(marie, WaitlistStatus.NOTIFIED);
        data.offer(second, "Luc", OfferStatus.PENDING, NOW);
        for (int i = 1; i <= 4; i++) {
            waiting(first, "P" + i, -i);
        }

        service.expireDue();

        // Marie and Luc joined first, and each was only offered the other slot.
        assertThat(pendingFor(first)).containsExactly("Luc", "P1", "P2");
        assertThat(pendingFor(second)).containsExactly("Marie", "P3", "P4");
    }

    @Test
    void aDemoClinicGetsItsWavesWithoutSendingAnything(CapturedOutput output) {
        Slot slot = slotWithExpiredOffer();
        jdbc.update("UPDATE clinics SET is_demo = TRUE");
        waiting(slot, "Paul", 1);

        service.expireDue();

        assertThat(pendingFor(slot)).containsExactly("Paul");
        assertThat(patientsWith(WaitlistStatus.NOTIFIED)).containsExactly("Paul");
        assertThat(SENT).isEmpty();
        assertThat(output).contains(
                "Demo clinic " + slot.getClinic().getId() + ": skipping external notification for offer");
    }

    @Test
    void nothingIsSentBeforeCommitNorAfterARollback() {
        Slot slot = slotWithExpiredOffer();
        waiting(slot, "Paul", 1);

        transaction.executeWithoutResult(status -> {
            service.expireDue();
            assertThat(pendingFor(slot)).containsExactly("Paul");
            status.setRollbackOnly();
        });
        assertThat(SENT).isEmpty();
        assertThat(offeredTo(slot)).containsExactly("Marie");

        transaction.executeWithoutResult(status -> {
            service.expireDue();
            assertThat(SENT).isEmpty();
        });
        assertThat(SENT).extracting(OfferNotification::patientName).containsExactly("Paul");
    }

    @Test
    void theWaveSizeMustBePositive() {
        assertThatThrownBy(() -> new OfferExpirationService(slots, offers, entries, null, null, null, null, 0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("app.offers.wave-size");
    }

    @RepeatedTest(10)
    void concurrentRunsCreateASingleWave() throws Exception {
        Slot slot = slotWithExpiredOffer();
        for (int i = 1; i <= 7; i++) {
            waiting(slot, "P" + i, 10 - i);
        }

        runConcurrently(List.of(this::expireDue, this::expireDue, this::expireDue));

        assertThat(pendingFor(slot)).containsExactly("P1", "P2", "P3");
        assertThat(SENT).hasSize(3);
    }

    @RepeatedTest(10)
    void aConcurrentClaimPreventsAnyWave() throws Exception {
        Slot slot = slotWithExpiredOffer();
        SlotOffer valid = data.pendingOffer(slot, "Luc");
        data.setEntryStatus(valid, WaitlistStatus.NOTIFIED);
        waiting(slot, "Paul", 1);

        runConcurrently(List.of(this::expireDue, () -> claims.claim(valid.getToken()), this::expireDue));

        assertThat(slots.findById(slot.getId()).orElseThrow().getStatus()).isEqualTo(SlotStatus.CLAIMED);
        assertThat(offeredTo(slot)).containsExactly("Marie", "Luc");
        assertThat(SENT).isEmpty();
    }

    private Object expireDue() {
        service.expireDue();
        return null;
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

    /** OPEN slot whose only offer, to Marie, is due but not yet expired by the job. */
    private Slot slotWithExpiredOffer() {
        Slot slot = data.slot(SlotStatus.OPEN);
        data.setEntryStatus(data.offer(slot, "Marie", OfferStatus.PENDING, NOW), WaitlistStatus.NOTIFIED);
        return slot;
    }

    private void expireOffersOf(Slot slot) {
        jdbc.update("UPDATE slot_offers SET expires_at = '2027-01-15 12:00:00' WHERE slot_id = ?", slot.getId());
    }

    private WaitlistEntry waiting(Slot slot, String patientName, long minutesAgo) {
        return waiting(slot.getClinic(), slot.getService(), patientName, minutesAgo);
    }

    private WaitlistEntry waiting(Clinic clinic, Service wanted, String patientName, long minutesAgo) {
        Instant createdAt = NOW.minusSeconds(60 * minutesAgo);
        return entries.save(TestData.consentingEntry(clinic, wanted, patientName, "patient@example.com", null,
                NotifyChannel.EMAIL, createdAt));
    }

    private List<SlotOffer> offersOf(Slot slot) {
        return offers.findDetailsBySlotId(slot.getId());
    }

    /** In the order of creation, whatever the status. */
    private List<String> offeredTo(Slot slot) {
        return offersOf(slot).stream().map(offer -> offer.getWaitlistEntry().getPatientName()).toList();
    }

    private List<String> pendingFor(Slot slot) {
        return offersOf(slot).stream().filter(offer -> offer.getStatus() == OfferStatus.PENDING)
                .map(offer -> offer.getWaitlistEntry().getPatientName()).toList();
    }

    private List<String> patientsWith(WaitlistStatus status) {
        return jdbc.queryForList("SELECT patient_name FROM waitlist_entries WHERE status = ?", String.class,
                status.name());
    }
}
