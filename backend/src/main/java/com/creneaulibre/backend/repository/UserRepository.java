package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.domain.UserRole;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Long> {

    boolean existsByEmail(String email);

    List<User> findByClinicIdOrderById(Long clinicId);

    /** Current role of the user, or empty if they are not, or no longer, in the clinic. Runs at each API request. */
    @Query("select u.role from User u where u.id = :id and u.clinic.id = :clinicId")
    Optional<UserRole> findRoleByIdAndClinicId(Long id, Long clinicId);

    /** @param demo whether the clinic of the user is a demo */
    record Account(String email, UserRole role, boolean demo) {
    }

    /** Current account of the user, or empty if they are not, or no longer, in the clinic. */
    @Query("""
            select new com.creneaulibre.backend.repository.UserRepository$Account(u.email, u.role, u.clinic.demo)
            from User u where u.id = :id and u.clinic.id = :clinicId
            """)
    Optional<Account> findAccountByIdAndClinicId(Long id, Long clinicId);

    /** SELECT ... FOR UPDATE, limited to the users of the clinic. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id and u.clinic.id = :clinicId")
    Optional<User> findByIdAndClinicIdForUpdate(Long id, Long clinicId);

    /** Avec la clinique, dont la connexion renvoie le nom et le slug hors transaction. */
    @EntityGraph(attributePaths = "clinic")
    Optional<User> findByEmail(String email);

    /** With the clinic, for the same reason. */
    @EntityGraph(attributePaths = "clinic")
    Optional<User> findWithClinicById(Long id);
}
