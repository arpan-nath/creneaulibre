package com.creneaulibre.backend.service;

import com.creneaulibre.backend.config.StackTraces;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Deletes the clinics of the public demo once they are too old; scheduled by DemoCleanupSchedulingConfig. */
@Service
public class DemoClinicCleanupService {

    private static final Logger log = LoggerFactory.getLogger(DemoClinicCleanupService.class);

    static final Duration RETENTION = Duration.ofHours(24);

    /**
     * Each table after those that refer to it. The foreign keys would cascade from clinics, but in an order chosen by
     * the database; slots, in particular, must go before the entries that claimed them.
     */
    private static final List<String> DELETIONS = List.of(
            "DELETE FROM slot_offers WHERE slot_id IN (SELECT id FROM slots WHERE clinic_id = ?)",
            "DELETE FROM slots WHERE clinic_id = ?",
            "DELETE FROM waitlist_entries WHERE clinic_id = ?",
            "DELETE FROM services WHERE clinic_id = ?",
            "DELETE FROM staff_invitations WHERE clinic_id = ?",
            "DELETE FROM audit_logs WHERE clinic_id = ?",
            "DELETE FROM users WHERE clinic_id = ?",
            // No foreign key: the email suppressions of the clinic go with it. Global SMS suppressions stay until START.
            "DELETE FROM contact_suppressions WHERE channel = 'EMAIL' AND clinic_id = ?",
            "DELETE FROM clinics WHERE id = ?");

    private final ClinicRepository clinics;
    private final SlotRepository slots;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final TransactionTemplate newTransaction;

    public DemoClinicCleanupService(ClinicRepository clinics, SlotRepository slots, JdbcTemplate jdbc, Clock clock,
            PlatformTransactionManager transactionManager) {
        this.clinics = clinics;
        this.slots = slots;
        this.jdbc = jdbc;
        this.clock = clock;
        // Always a new one: its persistence context ends with it, and never outlives the rows deleted by SQL.
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.newTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /**
     * Each clinic is deleted in its own transaction: if one fails, for example because a visitor is still using it,
     * the others are deleted anyway, and that one is retried at the next run. If they cannot be listed, nothing is
     * deleted until the next run.
     *
     * @return the number of deleted clinics
     */
    public int purgeExpired() {
        Instant limit = clock.instant().minus(RETENTION);
        List<Long> ids;
        try {
            ids = clinics.findDemoIdsCreatedBefore(limit);
        } catch (RuntimeException e) {
            log.error("Expired demo clinics could not be listed{}", StackTraces.withoutMessages(e));
            return 0;
        }
        int purged = 0;
        for (Long id : ids) {
            try {
                if (Boolean.TRUE.equals(newTransaction.execute(status -> purge(id, limit)))) {
                    purged++;
                }
            } catch (RuntimeException e) {
                log.error("Demo clinic {} could not be purged{}", id, StackTraces.withoutMessages(e));
            }
        }
        if (purged > 0) {
            log.info("{} demo clinic(s) purged", purged);
        }
        return purged;
    }

    /** @return false if the clinic is already gone, for example deleted by another instance of the application */
    private boolean purge(Long id, Instant limit) {
        // Checked again under the lock, right before an irreversible deletion.
        boolean expiredDemo = clinics.findByIdForUpdate(id)
                .filter(clinic -> clinic.isDemo() && clinic.getCreatedAt().isBefore(limit))
                .isPresent();
        if (!expiredDemo) {
            return false;
        }
        // The slots before their offers, like the claims and the expiration job, to avoid deadlocks with them.
        List<Long> slotIds = jdbc.queryForList("SELECT id FROM slots WHERE clinic_id = ?", Long.class, id);
        if (!slotIds.isEmpty()) {
            slots.findAllByIdForUpdate(slotIds);
        }
        DELETIONS.forEach(sql -> jdbc.update(sql, id));
        return true;
    }
}
