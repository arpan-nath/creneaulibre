package com.creneaulibre.backend.service;

import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.ChannelConsentStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.domain.WaitlistStatus;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Selects the patients to whom a slot can be offered. Shared by the cancellation and its preview, so that the preview
 * always announces the patients that the cancellation would notify.
 */
@Component
class OfferEligibility {

    private final WaitlistEntryRepository entries;
    private final SlotOfferRepository offers;
    private final ContactOptOuts optOuts;

    OfferEligibility(WaitlistEntryRepository entries, SlotOfferRepository offers, ContactOptOuts optOuts) {
        this.entries = entries;
        this.offers = offers;
        this.optOuts = optOuts;
    }

    /** Without any lock: only a snapshot. */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<WaitlistEntry> find(Slot slot, Instant now) {
        return select(slot, now, entries::findAllById);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public com.creneaulibre.backend.dto.CancelPreviewResponse preview(Slot slot, int waveSize, Instant now) {
        List<WaitlistEntry> eligible = find(slot, now);
        return com.creneaulibre.backend.dto.CancelPreviewResponse.from(
                slot, waveSize, eligible, optOuts.smsStatuses(eligible));
    }

    /**
     * Same patients, locked by id then sorted; those notified or cancelled in the meantime are left out. The slot must
     * already be locked.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<WaitlistEntry> findForUpdate(Slot slot, Instant now) {
        return select(slot, now, entries::findAllByIdForUpdate);
    }

    /**
     * Rules common to a cancellation and to the waves that follow it: WAITING for the same service of the same clinic,
     * never offered this slot, and notifiable on at least one of the chosen channels: consent, and no opt-out.
     *
     * <p>Uses the SMS status shown to the clinic: UNAVAILABLE cannot be notified by SMS, like OPTED_OUT.
     *
     * @param everOffered ids of the entries that already had an offer for this slot, whatever its status
     */
    static boolean accepts(Slot slot, Set<Long> everOffered, WaitlistEntry entry) {
        return entry.getStatus() == WaitlistStatus.WAITING
                && entry.getClinic().getId().equals(slot.getClinic().getId())
                && entry.getService().getId().equals(slot.getService().getId())
                && !everOffered.contains(entry.getId())
                && entry.notifiableChannel() != null;
    }

    private List<WaitlistEntry> select(Slot slot, Instant now,
            Function<Collection<Long>, List<WaitlistEntry>> load) {
        // Un créneau commencé n'est plus réclamable : ne pas gaspiller le tour des patients en attente.
        if (slot.hasStartedAt(now)) {
            return List.of();
        }
        List<Long> ids = entries.findWaitingIds(slot.getClinic().getId(), slot.getService().getId());
        if (ids.isEmpty()) {
            return List.of();
        }
        Set<Long> everOffered = offers.findEntryIdsEverOffered(slot.getId());
        List<WaitlistEntry> candidates = load.apply(ids).stream()
                .filter(entry -> accepts(slot, everOffered, entry))
                .sorted(OfferCreator.FIFO)
                .toList();
        return notifiable(candidates, optOuts);
    }

    /** Leaves out the entries that no chosen channel can reach, wherever the SMS opt-out comes from. */
    static List<WaitlistEntry> notifiable(List<WaitlistEntry> candidates, ContactOptOuts optOuts) {
        Map<Long, ChannelConsentStatus> sms = optOuts.smsStatuses(candidates);
        return candidates.stream()
                .filter(entry -> entry.notifiableChannel(sms.get(entry.getId())) != null)
                .toList();
    }
}
