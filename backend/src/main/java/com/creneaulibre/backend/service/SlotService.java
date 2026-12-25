package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.dto.CancelSlotResponse;
import com.creneaulibre.backend.dto.CreateSlotRequest;
import com.creneaulibre.backend.dto.SlotDto;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SlotService {

    static final Duration OFFER_VALIDITY = Duration.ofMinutes(30);
    /** 32 octets, soit 64 caractères hexadécimaux. */
    private static final int TOKEN_BYTES = 32;

    private final SlotRepository slots;
    private final ServiceRepository services;
    private final SlotOfferRepository offers;
    private final WaitlistEntryRepository entries;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public SlotService(SlotRepository slots, ServiceRepository services, SlotOfferRepository offers,
            WaitlistEntryRepository entries, Clock clock) {
        this.slots = slots;
        this.services = services;
        this.offers = offers;
        this.entries = entries;
        this.clock = clock;
    }

    /** @param status filtre, ou null pour tous les créneaux */
    @Transactional(readOnly = true)
    public List<SlotDto> list(Long clinicId, SlotStatus status) {
        List<Slot> found = status == null
                ? slots.findByClinicIdOrderByStartsAtAscIdAsc(clinicId)
                : slots.findByClinicIdAndStatusOrderByStartsAtAscIdAsc(clinicId, status);
        return found.stream().map(SlotDto::from).toList();
    }

    @Transactional
    public SlotDto create(Long clinicId, CreateSlotRequest request) {
        var service = services.findByIdAndClinicId(request.serviceId(), clinicId)
                .orElseThrow(ApiException::serviceNotFound);
        return SlotDto.from(slots.save(new Slot(
                service.getClinic(),
                service,
                request.practitionerName(),
                request.startsAt(),
                request.endsAt(),
                SlotStatus.BOOKED)));
    }

    /**
     * Libère un créneau réservé et crée une offre par patient en attente du même service.
     *
     * <p>Le verrou sur le créneau sérialise les annulations concurrentes : la seconde le trouve déjà OPEN.
     * Même ordre de verrouillage (créneau, puis entrées) et même isolation que {@link SlotClaimService}.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CancelSlotResponse cancel(Long clinicId, Long slotId) {
        Slot slot = slots.findByIdAndClinicIdForUpdate(slotId, clinicId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "SLOT_NOT_FOUND", "Créneau introuvable."));
        if (slot.getStatus() != SlotStatus.BOOKED) {
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_NOT_CANCELLABLE",
                    "Seul un créneau réservé peut être annulé.");
        }
        slot.open();

        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        // Un créneau commencé n'est plus réclamable : ne pas gaspiller le tour des patients en attente.
        List<WaitlistEntry> waiting = now.isBefore(slot.getStartsAt())
                ? entries.findWaitingForUpdate(clinicId, slot.getService().getId())
                : List.of();
        for (WaitlistEntry entry : waiting) {
            offers.save(new SlotOffer(
                    slot, entry, newToken(), OfferStatus.PENDING, now.plus(OFFER_VALIDITY), now));
            entry.markNotified();
        }
        return new CancelSlotResponse(SlotDto.from(slot), waiting.size());
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
