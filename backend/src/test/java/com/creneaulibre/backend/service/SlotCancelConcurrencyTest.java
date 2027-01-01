package com.creneaulibre.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.FixedClockConfig;
import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;

/** Volontairement sans @Transactional : chaque annulation valide sa propre transaction. */
@IntegrationTest
class SlotCancelConcurrencyTest {

    private static final int THREADS = 8;
    private static final int PATIENTS = 3;

    @Autowired
    private SlotService service;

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

    @RepeatedTest(10)
    void theSameSlotCancelledConcurrentlyCreatesItsOffersOnce() throws Exception {
        Slot slot = data.slot(SlotStatus.BOOKED);
        addPatients(slot);

        List<String> outcomes = cancelConcurrently(Collections.nCopies(THREADS, slot));

        assertThat(outcomes).filteredOn(("OK " + PATIENTS)::equals).hasSize(1);
        assertThat(outcomes).filteredOn("SLOT_NOT_BOOKED"::equals).hasSize(THREADS - 1);
        assertThat(offers.count()).isEqualTo(PATIENTS);
    }

    /** Deux créneaux libérés en même temps : chaque patient ne reçoit qu'une offre, sans interblocage. */
    @RepeatedTest(10)
    void aPatientIsNotOfferedTwoSlotsCancelledConcurrently() throws Exception {
        Slot first = data.slot(SlotStatus.BOOKED);
        Slot second = slots.save(new Slot(first.getClinic(), first.getService(), "Dr. Roy",
                first.getStartsAt(), first.getEndsAt(), SlotStatus.BOOKED));
        addPatients(first);

        List<String> outcomes = cancelConcurrently(List.of(first, second));

        assertThat(outcomes).containsExactlyInAnyOrder("OK " + PATIENTS, "OK 0");
        assertThat(offers.count()).isEqualTo(PATIENTS);
    }

    private void addPatients(Slot slot) {
        for (int i = 0; i < PATIENTS; i++) {
            entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), "Patient " + i,
                    "patient@example.com", null, NotifyChannel.EMAIL, FixedClockConfig.NOW));
        }
    }

    private List<String> cancelConcurrently(List<Slot> targets) throws Exception {
        CyclicBarrier start = new CyclicBarrier(targets.size());
        ExecutorService pool = Executors.newFixedThreadPool(targets.size());
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (Slot slot : targets) {
                futures.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        return "OK " + service.cancel(slot.getClinic().getId(), slot.getId()).offersSent();
                    } catch (ApiException e) {
                        return e.getCode();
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
}
