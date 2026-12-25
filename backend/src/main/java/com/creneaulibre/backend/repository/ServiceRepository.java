package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.Service;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ServiceRepository extends JpaRepository<Service, Long> {

    List<Service> findByClinicIdOrderById(Long clinicId);

    Optional<Service> findByIdAndClinicId(Long id, Long clinicId);

    /** SELECT ... FOR UPDATE : sérialise les inscriptions publiques à la liste d'attente du service. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Service s where s.id = :id and s.clinic.id = :clinicId")
    Optional<Service> findByIdAndClinicIdForUpdate(Long id, Long clinicId);
}
