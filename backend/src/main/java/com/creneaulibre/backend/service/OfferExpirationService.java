package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Expiration des offres et des créneaux (contrat, section 7) ; planifiée par ExpirationSchedulingConfig. */
@Service
public class OfferExpirationService {

    private static final Logger log = LoggerFactory.getLogger(OfferExpirationService.class);

    private final SlotRepository slots;
    private final SlotOfferRepository offers;
    private final WaitlistEntryRepository entries;
    private final WaitlistRequeue requeue;
    private final Clock clock;

    public OfferExpirationService(SlotRepository slots, SlotOfferRepository offers, WaitlistEntryRepository entries,
            WaitlistRequeue requeue, Clock clock) {
        this.slots = slots;
        this.offers = offers;
        this.entries = entries;
        this.requeue = requeue;
        this.clock = clock;
    }

    /**
     * Même isolation et même ordre de verrouillage que {@link SlotClaimService#claim} : créneaux, offres, entrées.
     * Les candidats sont repérés par id, sans verrou, puis leur état est relu une fois verrouillé : une offre
     * réclamée ou une entrée annulée entre-temps n'est jamais écrasée.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void expireDue() {
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        int expiredOffers = 0;
        int expiredSlots = 0;

        Set<Long> slotIds = new TreeSet<>(offers.findSlotIdsWithOffersDueAt(now));
        slotIds.addAll(slots.findOpenIdsStartedAt(now));
        if (!slotIds.isEmpty()) {
            List<Slot> locked = slots.findAllByIdForUpdate(slotIds);
            for (SlotOffer offer : offers.findPendingBySlotIdsForUpdate(slotIds)) {
                if (offer.isDueAt(now)) {
                    offer.expire();
                    expiredOffers++;
                }
            }
            for (Slot slot : locked) {
                if (slot.getStatus() == SlotStatus.OPEN && slot.hasStartedAt(now)) {
                    slot.expire();
                    expiredSlots++;
                }
            }
        }

        // Toutes les entrées concernées, pas seulement celles des offres ci-dessus : le job rattrape tout reliquat.
        List<Long> entryIds = entries.findNotifiedIdsWithoutPendingOffer();
        if (!entryIds.isEmpty()) {
            requeue.requeueWithoutPendingOffer(entries.findAllByIdForUpdate(entryIds));
        }

        if (expiredOffers > 0 || expiredSlots > 0 || !entryIds.isEmpty()) {
            log.info("Expiration : {} offre(s), {} créneau(x), {} inscription(s) réexaminée(s)",
                    expiredOffers, expiredSlots, entryIds.size());
        }
    }
}
