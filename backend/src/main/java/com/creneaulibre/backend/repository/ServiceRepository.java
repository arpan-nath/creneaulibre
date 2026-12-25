package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.Service;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ServiceRepository extends JpaRepository<Service, Long> {

    List<Service> findByClinicIdOrderById(Long clinicId);

    Optional<Service> findByIdAndClinicId(Long id, Long clinicId);
}
