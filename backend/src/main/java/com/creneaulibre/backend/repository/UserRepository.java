package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {
}
