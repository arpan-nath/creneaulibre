package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.WaitlistEntry;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface WaitlistEntryRepository extends JpaRepository<WaitlistEntry, Long> {

    List<WaitlistEntry> findByClinicIdOrderByCreatedAtAscIdAsc(Long clinicId);

    /** SELECT ... FOR UPDATE, dans un ordre stable pour éviter les interblocages entre annulations. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select e from WaitlistEntry e
            where e.clinic.id = :clinicId and e.service.id = :serviceId and e.status = WaitlistStatus.WAITING
            order by e.createdAt, e.id
            """)
    List<WaitlistEntry> findWaitingForUpdate(Long clinicId, Long serviceId);

    /** SELECT ... FOR UPDATE. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from WaitlistEntry e where e.id = :id")
    Optional<WaitlistEntry> findByIdForUpdate(Long id);
}
