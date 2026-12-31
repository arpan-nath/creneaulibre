package com.creneaulibre.backend.service;

import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Expiration des offres et des créneaux (contrat, section 7) ; planifiée par ExpirationSchedulingConfig. */
@Service
public class OfferExpirationService {

    private static final Logger log = LoggerFactory.getLogger(OfferExpirationService.class);

    /**
     * Patients offered the slot by each cascading wave. The first wave is not limited: the API contract says that a
     * cancellation offers the slot to all the matching WAITING entries. The following ones reach the patients who
     * joined, or became available again, since then; they are kept small so that few of them are told in vain, while
     * the slot is still offered to several at once.
     */
    static final int DEFAULT_WAVE_SIZE = 3;

    private final SlotRepository slots;
    private final SlotOfferRepository offers;
    private final WaitlistEntryRepository entries;
    private final WaitlistRequeue requeue;
    private final OfferCreator creator;
    private final ContactOptOuts optOuts;
    private final Clock clock;
    private final int waveSize;

    public OfferExpirationService(SlotRepository slots, SlotOfferRepository offers, WaitlistEntryRepository entries,
            WaitlistRequeue requeue, OfferCreator creator, ContactOptOuts optOuts, Clock clock,
            @Value("${app.offers.wave-size:" + DEFAULT_WAVE_SIZE + "}") int waveSize) {
        if (waveSize < 1) {
            throw new IllegalArgumentException("app.offers.wave-size must be at least 1: " + waveSize);
        }
        this.slots = slots;
        this.offers = offers;
        this.entries = entries;
        this.requeue = requeue;
        this.creator = creator;
        this.optOuts = optOuts;
        this.clock = clock;
        this.waveSize = waveSize;
    }

    /** Patients offered a slot by each wave that follows a cancellation. */
    public int getWaveSize() {
        return waveSize;
    }

    /**
     * Même isolation et même ordre de verrouillage que {@link SlotClaimService#claim} : créneaux, offres, entrées.
     * Les candidats sont repérés par id, sans verrou, puis leur état est relu une fois verrouillé : une offre
     * réclamée ou une entrée annulée entre-temps n'est jamais écrasée.
     *
     * <p>Each OPEN slot left without any PENDING offer is then offered to the next patients (see {@link NextWave}).
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void expireDue() {
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        int expiredOffers = 0;
        int expiredSlots = 0;
        List<NextWave> waves = new ArrayList<>();

        Set<Long> slotIds = new TreeSet<>(offers.findSlotIdsWithOffersDueAt(now));
        slotIds.addAll(slots.findOpenIdsStartedAt(now));
        slotIds.addAll(slots.findOpenIdsAwaitingNextWave(now));
        if (!slotIds.isEmpty()) {
            List<Slot> locked = slots.findAllByIdForUpdate(slotIds);
            Set<Long> stillOffered = new HashSet<>();
            for (SlotOffer offer : offers.findPendingBySlotIdsForUpdate(slotIds)) {
                if (offer.isDueAt(now)) {
                    offer.expire();
                    expiredOffers++;
                } else {
                    stillOffered.add(offer.getSlot().getId());
                }
            }
            for (Slot slot : locked) {
                if (slot.getStatus() != SlotStatus.OPEN) {
                    continue;
                }
                if (slot.hasStartedAt(now)) {
                    slot.expire();
                    expiredSlots++;
                } else if (!stillOffered.contains(slot.getId())) {
                    // Offers are only created with the slot locked: this list cannot change until the commit.
                    Set<Long> everOffered = offers.findEntryIdsEverOffered(slot.getId());
                    if (!everOffered.isEmpty()) {
                        waves.add(new NextWave(slot, everOffered));
                    }
                }
            }
        }

        // Toutes les entrées concernées, pas seulement celles des offres ci-dessus : le job rattrape tout reliquat.
        List<Long> requeuedIds = entries.findNotifiedIdsWithoutPendingOffer();
        // Locked all at once, to respect the order by id: a second batch could deadlock with a cancellation.
        Set<Long> entryIds = new TreeSet<>(requeuedIds);
        for (NextWave wave : waves) {
            entryIds.addAll(entries.findWaitingIds(
                    wave.slot().getClinic().getId(), wave.slot().getService().getId()));
        }
        int newOffers = 0;
        if (!entryIds.isEmpty()) {
            List<WaitlistEntry> locked = entries.findAllByIdForUpdate(entryIds);
            requeue.requeueWithoutPendingOffer(locked);
            for (NextWave wave : waves) {
                // The patients of a wave become NOTIFIED, and are therefore left out of the following ones.
                List<WaitlistEntry> next = OfferEligibility.notifiable(locked.stream()
                        .filter(wave::accepts).sorted(OfferCreator.FIFO).toList(), optOuts)
                        .stream().limit(waveSize).toList();
                if (!next.isEmpty()) {
                    creator.offer(wave.slot(), next, now);
                    newOffers += next.size();
                }
            }
        }

        if (expiredOffers > 0 || expiredSlots > 0 || !requeuedIds.isEmpty() || newOffers > 0) {
            log.info("Expiration : {} offre(s), {} créneau(x), {} inscription(s) réexaminée(s), {} offre(s) de relance",
                    expiredOffers, expiredSlots, requeuedIds.size(), newOffers);
        }
    }

    /**
     * Locked slot to offer again, to patients who were never offered it.
     *
     * @param everOffered ids of the entries that already had an offer for this slot, whatever its status
     */
    private record NextWave(Slot slot, Set<Long> everOffered) {

        /** Same rules as a cancellation, consent included. */
        boolean accepts(WaitlistEntry entry) {
            return OfferEligibility.accepts(slot, everOffered, entry);
        }
    }
}
