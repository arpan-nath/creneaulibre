package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.Clinic;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ClinicRepository extends JpaRepository<Clinic, Long> {

    boolean existsBySlug(String slug);

    Optional<Clinic> findBySlug(String slug);

    Optional<Clinic> findByCalendarFeedToken(String calendarFeedToken);

    /** Does not load the clinic: its subscription must only be read once the clinic is locked. */
    @Query("select c.id from Clinic c where c.stripeSubscriptionId = :subscriptionId")
    Optional<Long> findIdByStripeSubscriptionId(String subscriptionId);

    /** Does not load the clinic either. */
    @Query("select c.id from Clinic c where c.stripeCustomerId = :customerId")
    Optional<Long> findIdByStripeCustomerId(String customerId);

    @Query("select c.id from Clinic c where c.demo = true and c.createdAt < :limit order by c.id")
    List<Long> findDemoIdsCreatedBefore(Instant limit);

    /** SELECT ... FOR UPDATE. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Clinic c where c.id = :id")
    Optional<Clinic> findByIdForUpdate(Long id);
}
