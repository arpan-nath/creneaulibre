package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.domain.WaitlistStatus;
import com.creneaulibre.backend.dto.CancelSlotResponse;
import com.creneaulibre.backend.dto.CreateSlotRequest;
import com.creneaulibre.backend.dto.SlotDto;
import com.creneaulibre.backend.dto.SlotOfferDto;
import com.creneaulibre.backend.notification.OfferNotification;
import com.creneaulibre.backend.notification.OffersCreatedEvent;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SlotService {

    private static final Logger log = LoggerFactory.getLogger(SlotService.class);

    static final Duration OFFER_VALIDITY = Duration.ofMinutes(30);
    /** 32 octets, soit 64 caractères hexadécimaux. */
    private static final int TOKEN_BYTES = 32;

    private final ClinicRepository clinics;
    private final SlotRepository slots;
    private final ServiceRepository services;
    private final SlotOfferRepository offers;
    private final WaitlistEntryRepository entries;
    private final ClaimLinks links;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public SlotService(ClinicRepository clinics, SlotRepository slots, ServiceRepository services,
            SlotOfferRepository offers, WaitlistEntryRepository entries, ClaimLinks links,
            ApplicationEventPublisher events, Clock clock) {
        this.clinics = clinics;
        this.slots = slots;
        this.services = services;
        this.offers = offers;
        this.entries = entries;
        this.links = links;
        this.events = events;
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

    @Transactional(readOnly = true)
    public List<SlotOfferDto> listOffers(Long clinicId, Long slotId) {
        if (!slots.existsByIdAndClinicId(slotId, clinicId)) {
            throw ApiException.notFound("Créneau introuvable.");
        }
        Instant now = clock.instant();
        return offers.findDetailsBySlotId(slotId).stream()
                .map(offer -> SlotOfferDto.from(offer, links.claimUrl(offer.getToken()), now))
                .toList();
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
     * Frees a booked slot and creates one offer per patient waiting for the same service. Reserved to clinics with a
     * subscription or a running trial, which is checked first, whatever the slot.
     *
     * <p>The lock on the slot serializes concurrent cancellations: the second one finds it already OPEN.
     * Same locking order (slot, then entries) and same isolation as {@link SlotClaimService}.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CancelSlotResponse cancel(Long clinicId, Long slotId) {
        Clinic clinic = clinics.findById(clinicId).orElseThrow(() -> ApiException.notFound("Clinique introuvable."));
        if (!clinic.isSubscribedAt(clock.instant())) {
            throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "SUBSCRIPTION_REQUIRED",
                    "Un abonnement actif est requis pour proposer un créneau aux patients en attente.");
        }
        Slot slot = slots.findByIdAndClinicIdForUpdate(slotId, clinicId).orElseThrow(() ->
                ApiException.notFound("Créneau introuvable."));
        if (slot.getStatus() != SlotStatus.BOOKED) {
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_NOT_BOOKED",
                    "Seul un créneau réservé peut être annulé.");
        }
        slot.open();

        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        // Un créneau commencé n'est plus réclamable : ne pas gaspiller le tour des patients en attente.
        List<WaitlistEntry> waiting = now.isBefore(slot.getStartsAt())
                ? lockWaiting(clinicId, slot.getService().getId())
                : List.of();
        List<OfferNotification> notifications = new ArrayList<>();
        for (WaitlistEntry entry : waiting) {
            SlotOffer offer = offers.save(new SlotOffer(
                    slot, entry, newToken(), OfferStatus.PENDING, now.plus(OFFER_VALIDITY), now));
            entry.markNotified();
            List<OfferNotification> messages =
                    OfferNotification.forOffer(offer, links.claimUrl(offer.getToken()));
            if (messages.isEmpty()) {
                log.warn("Offre {} : aucune coordonnée pour le canal {}", offer.getId(), entry.getNotifyChannel());
            }
            notifications.addAll(messages);
        }
        // Les envois n'ont lieu qu'après le commit (voir OfferNotificationListener).
        events.publishEvent(new OffersCreatedEvent(notifications));
        return new CancelSlotResponse(SlotDto.from(slot), waiting.size());
    }

    /** Verrouillées par id, puis rendues par ancienneté ; celles notifiées ou annulées entre-temps sont écartées. */
    private List<WaitlistEntry> lockWaiting(Long clinicId, Long serviceId) {
        List<Long> ids = entries.findWaitingIds(clinicId, serviceId);
        if (ids.isEmpty()) {
            return List.of();
        }
        return entries.findAllByIdForUpdate(ids).stream()
                .filter(entry -> entry.getStatus() == WaitlistStatus.WAITING)
                .sorted(Comparator.comparing(WaitlistEntry::getCreatedAt).thenComparing(WaitlistEntry::getId))
                .toList();
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
