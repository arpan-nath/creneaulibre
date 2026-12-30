package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.Clinic;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * Aggregates of all the clinics but the demos, one row per clinic: a clinic without any matching data is absent. In
 * JPQL, so that the dates are read in UTC on both MySQL and H2.
 */
public interface AdminStatsRepository extends Repository<Clinic, Long> {

    record Count(Long clinicId, long total) {
    }

    record Slots(Long clinicId, long total, Instant lastCreatedAt, Instant lastUpdatedAt) {
    }

    record Entries(Long clinicId, long total, Instant lastCreatedAt) {
    }

    record AuditLogs(Long clinicId, Instant lastCreatedAt) {
    }

    record Offers(Long clinicId, long sent, long claimed, Instant lastSentAt, Instant lastClaimedAt) {
    }

    record ClinicEmail(Long clinicId, String email) {
    }

    @Query("select c from Clinic c where c.demo = false")
    List<Clinic> findClinics();

    @Query("select count(c) from Clinic c where c.demo = true")
    long countDemoClinics();

    @Query("""
            select new com.creneaulibre.backend.repository.AdminStatsRepository$Count(u.clinic.id, count(u))
            from User u where u.clinic.demo = false group by u.clinic.id
            """)
    List<Count> countUsers();

    /**
     * The OWNER accounts, outside the demos, that have one of the emails.
     *
     * @param emails in lower case; the database may match more of them, for example if it ignores the accents
     */
    @Query("""
            select new com.creneaulibre.backend.repository.AdminStatsRepository$ClinicEmail(u.clinic.id, u.email)
            from User u where u.clinic.demo = false and u.role = com.creneaulibre.backend.domain.UserRole.OWNER
                and lower(u.email) in :emails
            """)
    List<ClinicEmail> findOwnersByEmails(Collection<String> emails);

    @Query("""
            select new com.creneaulibre.backend.repository.AdminStatsRepository$Count(s.clinic.id, count(s))
            from Service s where s.clinic.demo = false group by s.clinic.id
            """)
    List<Count> countServices();

    @Query("""
            select new com.creneaulibre.backend.repository.AdminStatsRepository$Slots(
                s.clinic.id, count(s), max(s.createdAt), max(s.updatedAt))
            from Slot s where s.clinic.demo = false group by s.clinic.id
            """)
    List<Slots> summarizeSlots();

    @Query("""
            select new com.creneaulibre.backend.repository.AdminStatsRepository$Entries(
                e.clinic.id, count(e), max(e.createdAt))
            from WaitlistEntry e where e.clinic.demo = false group by e.clinic.id
            """)
    List<Entries> summarizeWaitlist();

    @Query("""
            select new com.creneaulibre.backend.repository.AdminStatsRepository$Offers(
                o.slot.clinic.id, count(o),
                sum(case when o.status = com.creneaulibre.backend.domain.OfferStatus.CLAIMED then 1L else 0L end),
                max(o.sentAt), max(o.claimedAt))
            from SlotOffer o where o.slot.clinic.demo = false group by o.slot.clinic.id
            """)
    List<Offers> summarizeOffers();

    @Query("""
            select new com.creneaulibre.backend.repository.AdminStatsRepository$AuditLogs(
                a.clinicId, max(a.createdAt))
            from AuditLog a join Clinic c on c.id = a.clinicId where c.demo = false group by a.clinicId
            """)
    List<AuditLogs> summarizeAuditLogs();
}
