package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.User;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    boolean existsByEmail(String email);

    /** Avec la clinique, dont la connexion renvoie le nom et le slug hors transaction. */
    @EntityGraph(attributePaths = "clinic")
    Optional<User> findByEmail(String email);

    /** With the clinic, for the same reason. */
    @EntityGraph(attributePaths = "clinic")
    Optional<User> findWithClinicById(Long id);
}
