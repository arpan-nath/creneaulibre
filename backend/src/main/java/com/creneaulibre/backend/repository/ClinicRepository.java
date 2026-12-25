package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.Clinic;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClinicRepository extends JpaRepository<Clinic, Long> {

    boolean existsBySlug(String slug);

    Optional<Clinic> findBySlug(String slug);
}
