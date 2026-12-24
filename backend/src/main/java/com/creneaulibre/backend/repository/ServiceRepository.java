package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.Service;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ServiceRepository extends JpaRepository<Service, Long> {
}
