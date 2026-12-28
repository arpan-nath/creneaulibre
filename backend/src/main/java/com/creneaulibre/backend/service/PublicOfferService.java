package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.dto.PublicOfferResponse;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.service.SlotClaimException.Reason;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PublicOfferService {

    private final SlotOfferRepository offers;
    private final Clock clock;

    public PublicOfferService(SlotOfferRepository offers, Clock clock) {
        this.offers = offers;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PublicOfferResponse get(String token) {
        SlotOffer offer = offers.findDetailsByToken(token)
                .orElseThrow(() -> new SlotClaimException(Reason.OFFER_NOT_FOUND));
        Slot slot = offer.getSlot();
        Clinic clinic = slot.getClinic();
        return new PublicOfferResponse(
                offer.getToken(),
                offer.displayedStatusAt(clock.instant()),
                offer.getExpiresAt(),
                clinic.getName(),
                slot.getService().getName(),
                slot.getPractitionerName(),
                slot.getStartsAt(),
                slot.getEndsAt(),
                clinic.getAddress(),
                clinic.getPhone());
    }
}
