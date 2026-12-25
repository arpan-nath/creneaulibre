package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Règle de ré-éligibilité du contrat : NOTIFIED redevient WAITING quand il ne reste aucune offre PENDING. */
@Component
class WaitlistRequeue {

    private final SlotOfferRepository offers;

    WaitlistRequeue(SlotOfferRepository offers) {
        this.offers = offers;
    }

    /**
     * Les entrées doivent être verrouillées et la transaction en READ_COMMITTED : si un même patient perd deux
     * offres dans deux transactions concurrentes, la seconde doit voir la première offre close.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requeueWithoutPendingOffer(List<WaitlistEntry> lockedEntries) {
        if (lockedEntries.isEmpty()) {
            return;
        }
        Set<Long> stillOffered = offers.findEntryIdsWithPendingOffer(
                lockedEntries.stream().map(WaitlistEntry::getId).toList());
        lockedEntries.stream()
                .filter(entry -> !stillOffered.contains(entry.getId()))
                .forEach(WaitlistEntry::requeue);
    }
}
