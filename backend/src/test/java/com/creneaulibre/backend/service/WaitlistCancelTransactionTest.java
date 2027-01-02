package com.creneaulibre.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.AuditAction;
import com.creneaulibre.backend.domain.AuditEntityType;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.domain.WaitlistStatus;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.domain.NotifyChannel;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * m2: proves that erasing contact details happens inside the same transaction as cancelling the entry.
 * Moving erasure after the transaction fails the in-transaction observation; moving it before or into a separate
 * transaction fails the rollback assertion.
 */
@IntegrationTest
class WaitlistCancelTransactionTest {

    @Autowired
    private ServiceRepository services;
    @Autowired
    private SlotRepository slots;
    @Autowired
    private SlotOfferRepository offers;
    @Autowired
    private WaitlistEntryRepository entries;
    @Autowired
    private ContactOptOuts optOuts;
    @Autowired
    private SignedInUser signedInUser;
    @Autowired
    private Clock clock;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TestData data;

    @BeforeEach
    void clear() {
        data.clear();
    }

    @Test
    void erasureIsVisibleInsideTheCancelTransactionAndRollsBackWithIt() {
        Slot slot = data.slot(SlotStatus.OPEN);
        WaitlistEntry entry = entries.save(new WaitlistEntry(slot.getClinic(), slot.getService(), "Marie Tremblay",
                "marie@example.com", "+15145550101", NotifyChannel.BOTH, clock.instant(), RandomTokens.next()));
        long clinicId = slot.getClinic().getId();
        long entryId = entry.getId();
        String originalToken = entry.getUnsubscribeToken();
        assertThat(entry.getPatientEmail()).isNotBlank();

        AtomicBoolean auditCalled = new AtomicBoolean(false);
        AtomicReference<Map<String, Object>> observedInTx = new AtomicReference<>();

        AuditService failingAudit = new AuditService(null, null, null, null) {
            @Override
            public void record(Long cId, AuditAction action, AuditEntityType entityType, Long entityId,
                    Map<String, Object> metadata) {
                auditCalled.set(true);
                // Runs inside the cancel transaction: erasure must already be flushed to the database here.
                observedInTx.set(jdbc.queryForMap(
                        "SELECT status, patient_name, patient_email, patient_phone, unsubscribe_token "
                                + "FROM waitlist_entries WHERE id = ?", entityId));
                throw new IllegalStateException("simulated failure inside cancel transaction");
            }
        };

        WaitlistService service = new WaitlistService(services, slots, offers, entries, optOuts, signedInUser,
                failingAudit, clock, transactionManager);

        assertThatThrownBy(() -> service.cancel(clinicId, entryId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("simulated failure inside cancel transaction");

        assertThat(auditCalled).isTrue();
        // Inside the transaction, the entry was already cancelled and erased (fails if erasure runs after the tx).
        assertThat(observedInTx.get().get("status")).isEqualTo("CANCELLED");
        assertThat(observedInTx.get().get("patient_name")).isEqualTo("");
        assertThat(observedInTx.get().get("patient_email")).isNull();
        assertThat(observedInTx.get().get("patient_phone")).isNull();
        assertThat(observedInTx.get().get("unsubscribe_token")).isNotEqualTo(originalToken);

        // After the rollback, neither status nor PII changed (fails if erasure runs before or in a separate tx).
        Map<String, Object> afterRollback = jdbc.queryForMap(
                "SELECT status, patient_name, patient_email, patient_phone, unsubscribe_token "
                        + "FROM waitlist_entries WHERE id = ?", entryId);
        assertThat(afterRollback.get("status")).isEqualTo(WaitlistStatus.WAITING.name());
        assertThat(afterRollback.get("patient_name")).isEqualTo("Marie Tremblay");
        assertThat(afterRollback.get("patient_email")).isEqualTo(entry.getPatientEmail());
        assertThat(afterRollback.get("unsubscribe_token")).isEqualTo(originalToken);
    }
}
