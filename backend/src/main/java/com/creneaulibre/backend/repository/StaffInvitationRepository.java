package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.InvitationStatus;
import com.creneaulibre.backend.domain.StaffInvitation;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface StaffInvitationRepository extends JpaRepository<StaffInvitation, Long> {

    /** Most recent first. */
    List<StaffInvitation> findByClinicIdOrderByIdDesc(Long clinicId);

    boolean existsByClinicIdAndEmailAndStatusAndExpiresAtAfter(
            Long clinicId, String email, InvitationStatus status, Instant now);

    /** Without lock, with the clinic shown on the public page. */
    @EntityGraph(attributePaths = "clinic")
    Optional<StaffInvitation> findByToken(String token);

    /** SELECT ... FOR UPDATE. The clinic is not fetched, so that its row is not locked too. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from StaffInvitation i where i.token = :token")
    Optional<StaffInvitation> findByTokenForUpdate(String token);

    /** SELECT ... FOR UPDATE, limited to the invitations of the clinic. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from StaffInvitation i where i.id = :id and i.clinic.id = :clinicId")
    Optional<StaffInvitation> findByIdAndClinicIdForUpdate(Long id, Long clinicId);
}
