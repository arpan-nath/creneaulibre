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

    boolean existsByIdAndClinicId(Long id, Long clinicId);

    @Query("select s.id from Slot s where s.status = SlotStatus.OPEN and s.startsAt <= :now")
    List<Long> findOpenIdsStartedAt(Instant now);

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
