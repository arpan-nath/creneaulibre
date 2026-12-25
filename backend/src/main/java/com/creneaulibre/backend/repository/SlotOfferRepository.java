package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.SlotOffer;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface SlotOfferRepository extends JpaRepository<SlotOffer, Long> {

    /** Ne charge pas l'offre : son état ne doit être lu qu'une fois le créneau verrouillé. */
    @Query("select o.slot.id from SlotOffer o where o.token = :token")
    Optional<Long> findSlotIdByToken(String token);

    /** Sans verrou, avec tout ce qu'affiche la page publique de l'offre. */
    @Query("""
            select o from SlotOffer o
            join fetch o.slot s join fetch s.clinic join fetch s.service
            where o.token = :token
            """)
    Optional<SlotOffer> findDetailsByToken(String token);

    /** SELECT ... FOR UPDATE. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from SlotOffer o where o.token = :token")
    Optional<SlotOffer> findByTokenForUpdate(String token);

    @Modifying(flushAutomatically = true)
    @Query("""
            update SlotOffer o set o.status = OfferStatus.SUPERSEDED
            where o.slot.id = :slotId and o.id <> :claimedOfferId and o.status = OfferStatus.PENDING
            """)
    int supersedeOtherPendingOffers(Long slotId, Long claimedOfferId);
}
