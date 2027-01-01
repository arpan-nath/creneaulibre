package com.creneaulibre.backend.repository;

import com.creneaulibre.backend.domain.SlotOffer;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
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

    /** Without any lock, with everything needed to send its messages. */
    @Query("""
            select o from SlotOffer o
            join fetch o.slot s join fetch s.clinic join fetch s.service
            join fetch o.waitlistEntry e join fetch e.clinic
            where o.id = :id
            """)
    Optional<SlotOffer> findForDelivery(Long id);

    /** SELECT ... FOR UPDATE. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from SlotOffer o where o.token = :token")
    Optional<SlotOffer> findByTokenForUpdate(String token);

    @Query("""
            select o from SlotOffer o
            join fetch o.slot join fetch o.waitlistEntry
            where o.slot.id = :slotId
            order by o.id
            """)
    List<SlotOffer> findDetailsBySlotId(Long slotId);

    @Query("""
            select distinct o.slot.id from SlotOffer o
            where o.waitlistEntry.id = :entryId and o.status = OfferStatus.PENDING
            """)
    List<Long> findSlotIdsWithPendingOfferTo(Long entryId);

    /** SELECT ... FOR UPDATE des offres d'une entrée ; les créneaux donnés doivent déjà être verrouillés. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select o from SlotOffer o
            where o.waitlistEntry.id = :entryId and o.slot.id in :slotIds and o.status = OfferStatus.PENDING
            order by o.id
            """)
    List<SlotOffer> findPendingByEntryIdForUpdate(Long entryId, Collection<Long> slotIds);

    /** SELECT ... FOR UPDATE ; les créneaux doivent déjà être verrouillés. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from SlotOffer o where o.slot.id in :slotIds and o.status = OfferStatus.PENDING order by o.id")
    List<SlotOffer> findPendingBySlotIdsForUpdate(Collection<Long> slotIds);

    @Query("""
            select distinct s.id from SlotOffer o join o.slot s
            where o.status = OfferStatus.PENDING and (o.expiresAt <= :now or s.startsAt <= :now)
            """)
    List<Long> findSlotIdsWithOffersDueAt(Instant now);

    /** Parmi les entrées données, celles qui ont encore une offre PENDING, sur n'importe quel créneau. */
    @Query("""
            select distinct o.waitlistEntry.id from SlotOffer o
            where o.waitlistEntry.id in :entryIds and o.status = OfferStatus.PENDING
            """)
    Set<Long> findEntryIdsWithPendingOffer(Collection<Long> entryIds);

    /** Entries that were ever offered the slot, whatever became of the offer. */
    @Query("select distinct o.waitlistEntry.id from SlotOffer o where o.slot.id = :slotId")
    Set<Long> findEntryIdsEverOffered(Long slotId);

    /** Slots of the clinic claimed from {@code start} (inclusive) to {@code end} (exclusive). */
    @Query("""
            select count(distinct s.id) from SlotOffer o join o.slot s
            where s.clinic.id = :clinicId and s.status = SlotStatus.CLAIMED
                and o.status = OfferStatus.CLAIMED and o.claimedAt >= :start and o.claimedAt < :end
            """)
    long countSlotsClaimedBetween(Long clinicId, Instant start, Instant end);

    /**
     * Total price, in cents, of exactly the slots counted by {@link #countSlotsClaimedBetween}; a service without a
     * price counts as 0. No join to the offers here: a slot with several of them would be summed several times.
     */
    @Query("""
            select coalesce(sum(coalesce(v.priceCents, 0)), 0L) from Slot s join s.service v
            where s.clinic.id = :clinicId and s.status = SlotStatus.CLAIMED and exists (
                select 1 from SlotOffer o
                where o.slot = s and o.status = OfferStatus.CLAIMED
                    and o.claimedAt >= :start and o.claimedAt < :end)
            """)
    long sumPriceCentsOfSlotsClaimedBetween(Long clinicId, Instant start, Instant end);
}
