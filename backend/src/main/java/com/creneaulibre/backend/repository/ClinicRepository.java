package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.Clinic;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClinicRepository extends JpaRepository<Clinic, Long> {

    boolean existsBySlug(String slug);
}
