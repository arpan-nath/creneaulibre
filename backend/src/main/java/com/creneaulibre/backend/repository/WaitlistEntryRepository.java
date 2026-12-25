package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.WaitlistEntry;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface WaitlistEntryRepository extends JpaRepository<WaitlistEntry, Long> {

    List<WaitlistEntry> findByClinicIdOrderByCreatedAtAscIdAsc(Long clinicId);

    boolean existsByIdAndClinicId(Long id, Long clinicId);

    record Contact(String email, String phone) {
    }

    /** Coordonnées, telles que stockées, des inscriptions WAITING ou NOTIFIED. */
    @Query("""
            select new com.creneaulibre.backend.repository.WaitlistEntryRepository$Contact(
                e.patientEmail, e.patientPhone)
            from WaitlistEntry e
            where e.clinic.id = :clinicId and e.service.id = :serviceId
                and e.status in (WaitlistStatus.WAITING, WaitlistStatus.NOTIFIED)
            """)
    List<Contact> findActiveContacts(Long clinicId, Long serviceId);

    @Query("""
            select count(e) from WaitlistEntry e
            where e.clinic.id = :clinicId and e.status in (WaitlistStatus.WAITING, WaitlistStatus.NOTIFIED)
            """)
    long countActive(Long clinicId);

    /** Sans verrou ni chargement : l'état des entrées ne doit être lu qu'une fois celles-ci verrouillées. */
    @Query("""
            select e.id from WaitlistEntry e
            where e.clinic.id = :clinicId and e.service.id = :serviceId and e.status = WaitlistStatus.WAITING
            """)
    List<Long> findWaitingIds(Long clinicId, Long serviceId);

    @Query("""
            select e.id from WaitlistEntry e
            where e.status = WaitlistStatus.NOTIFIED and not exists (
                select 1 from SlotOffer o where o.waitlistEntry = e and o.status = OfferStatus.PENDING)
            """)
    List<Long> findNotifiedIdsWithoutPendingOffer();

    /**
     * SELECT ... FOR UPDATE, par id croissant : l'ordre commun à toutes les transactions, contre les interblocages.
     * Le seul critère est la clé primaire, car MySQL verrouille dans l'ordre de l'index parcouru, pas de ORDER BY.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from WaitlistEntry e where e.id in :ids order by e.id")
    List<WaitlistEntry> findAllByIdForUpdate(Collection<Long> ids);
}
