package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.service.SlotClaimException.Reason;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SlotClaimService {

    private final SlotRepository slots;
    private final SlotOfferRepository offers;
    private final WaitlistEntryRepository entries;
    private final WaitlistRequeue requeue;
    private final Clock clock;

    public SlotClaimService(SlotRepository slots, SlotOfferRepository offers, WaitlistEntryRepository entries,
            WaitlistRequeue requeue, Clock clock) {
        this.slots = slots;
        this.offers = offers;
        this.entries = entries;
        this.requeue = requeue;
        this.clock = clock;
    }

    /**
     * Réclame le créneau de l'offre : un seul appel peut réussir par créneau ouvert.
     *
     * <p>Les verrous sont toujours pris dans l'ordre créneau, offres, entrées (par id), pour éviter les interblocages.
     * READ_COMMITTED évite les verrous d'intervalle (gap locks) de MySQL entre créneaux voisins.
     *
     * <p>Priorité stricte des refus (contrat, section 6) : introuvable, déjà pris, expiré, inscription inéligible.
     *
     * @throws SlotClaimException si la réclamation est refusée
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SlotClaimResult claim(String token) {
        Slot slot = offers.findSlotIdByToken(token)
                .flatMap(slots::findByIdForUpdate)
                .orElseThrow(() -> new SlotClaimException(Reason.OFFER_NOT_FOUND));
        SlotOffer offer = offers.findByTokenForUpdate(token)
                .orElseThrow(() -> new SlotClaimException(Reason.OFFER_NOT_FOUND));

        // Lue après l'attente du verrou, qui a pu durer ; tronquée car DATETIME est à la seconde.
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        switch (offer.statusAt(now)) {
            case CLAIMED, SUPERSEDED -> throw new SlotClaimException(Reason.SLOT_ALREADY_CLAIMED);
            case EXPIRED -> throw new SlotClaimException(Reason.OFFER_EXPIRED);
            case PENDING -> { }
        }

        // Le gagnant et les perdants en une seule fois : verrouiller le gagnant d'abord romprait l'ordre par id.
        List<SlotOffer> pending = offers.findPendingBySlotIdsForUpdate(List.of(slot.getId()));
        List<WaitlistEntry> locked = entries.findAllByIdForUpdate(
                pending.stream().map(o -> o.getWaitlistEntry().getId()).toList());
        Long entryId = offer.getWaitlistEntry().getId();
        WaitlistEntry entry = locked.stream().filter(e -> e.getId().equals(entryId)).findFirst().orElseThrow();
        if (entry.isClosed()) {
            throw new SlotClaimException(Reason.WAITLIST_ENTRY_INELIGIBLE);
        }
        // Cas absent du contrat : un créneau BOOKED ou EXPIRED n'est jamais réclamable.
        if (slot.getStatus() != SlotStatus.OPEN) {
            throw new SlotClaimException(Reason.SLOT_ALREADY_CLAIMED);
        }

        slot.claimBy(entry);
        offer.markClaimed(now);
        entry.markClaimed();
        pending.stream().filter(o -> !o.getId().equals(offer.getId())).forEach(SlotOffer::supersede);
        requeue.requeueWithoutPendingOffer(locked);

        Clinic clinic = slot.getClinic();
        return new SlotClaimResult(
                slot.getId(), slot.getStartsAt(), clinic.getName(), clinic.getAddress(), clinic.getPhone());
    }
}
