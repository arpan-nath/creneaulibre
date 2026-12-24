package com.creneaulibre.backend.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

@IntegrationTest
class SlotOptimisticLockTest {

    @Autowired
    private TestData data;

    @Autowired
    private SlotRepository slots;

    @BeforeEach
    @AfterEach
    void clear() {
        data.clear();
    }

    @Test
    void rejectsAnUpdateBasedOnAStaleVersion() {
        Slot slot = data.slot(SlotStatus.OPEN);
        WaitlistEntry marie = data.pendingOffer(slot, "Marie").getWaitlistEntry();
        WaitlistEntry paul = data.pendingOffer(slot, "Paul").getWaitlistEntry();
        Slot first = slots.findById(slot.getId()).orElseThrow();
        Slot stale = slots.findById(slot.getId()).orElseThrow();

        first.claimBy(marie);
        slots.save(first);
        stale.claimBy(paul);

        assertThatThrownBy(() -> slots.save(stale)).isInstanceOf(ObjectOptimisticLockingFailureException.class);
        Slot saved = slots.findById(slot.getId()).orElseThrow();
        assertThat(saved.getVersion()).isEqualTo(1);
        assertThat(saved.getClaimedByEntry().getId()).isEqualTo(marie.getId());
    }
}
