package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface SlotRepository extends JpaRepository<Slot, Long> {

    List<Slot> findByClinicIdOrderByStartsAtAscIdAsc(Long clinicId);

    List<Slot> findByClinicIdAndStatusOrderByStartsAtAscIdAsc(Long clinicId, SlotStatus status);

    /** With the service, in the order of the calendar feed. */
    @Query("""
            select s from Slot s join fetch s.service
            where s.clinic.id = :clinicId and s.status in :statuses
            order by s.startsAt, s.id
            """)
    List<Slot> findWithServiceByStatus(Long clinicId, Collection<SlotStatus> statuses);

    /** What makes two slots of the same service identical. */
    record Appointment(String practitionerName, Instant startsAt, Instant endsAt) {
    }

    /** Slots of any status starting after the given date. */
    @Query("""
            select new com.creneaulibre.backend.repository.SlotRepository$Appointment(
                s.practitionerName, s.startsAt, s.endsAt)
            from Slot s
            where s.clinic.id = :clinicId and s.service.id = :serviceId and s.startsAt > :start
            """)
    List<Appointment> findAppointmentsAfter(Long clinicId, Long serviceId, Instant start);

    Optional<Slot> findByIdAndClinicId(Long id, Long clinicId);

    boolean existsByIdAndClinicId(Long id, Long clinicId);

    @Query("select s.id from Slot s where s.status = SlotStatus.OPEN and s.startsAt <= :now")
    List<Long> findOpenIdsStartedAt(Instant now);

    /**
     * Slots ready for another wave of offers: OPEN, not started, already offered but with no PENDING offer left, and
     * with at least one matching WAITING entry that was never offered this slot. Without lock: only a hint.
     */
    @Query("""
            select s.id from Slot s
            where s.status = SlotStatus.OPEN and s.startsAt > :now
                and exists (select 1 from SlotOffer o where o.slot = s)
                and not exists (select 1 from SlotOffer o where o.slot = s and o.status = OfferStatus.PENDING)
                and exists (
                    select 1 from WaitlistEntry e
                    where e.clinic = s.clinic and e.service = s.service and e.status = WaitlistStatus.WAITING
                        and not exists (select 1 from SlotOffer o where o.slot = s and o.waitlistEntry = e))
            """)
    List<Long> findOpenIdsAwaitingNextWave(Instant now);

    /** SELECT ... FOR UPDATE, par id croissant pour éviter les interblocages. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Slot s where s.id in :ids order by s.id")
    List<Slot> findAllByIdForUpdate(Collection<Long> ids);

    /** SELECT ... FOR UPDATE. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Slot s where s.id = :id")
    Optional<Slot> findByIdForUpdate(Long id);

    /** SELECT ... FOR UPDATE, limité aux créneaux de la clinique. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Slot s where s.id = :id and s.clinic.id = :clinicId")
    Optional<Slot> findByIdAndClinicIdForUpdate(Long id, Long clinicId);
}
