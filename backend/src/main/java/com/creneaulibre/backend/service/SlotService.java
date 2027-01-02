package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.AuditAction;
import com.creneaulibre.backend.domain.AuditEntityType;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.dto.CancelPreviewResponse;
import com.creneaulibre.backend.dto.CancelSlotResponse;
import com.creneaulibre.backend.dto.CreateSlotRequest;
import com.creneaulibre.backend.dto.SlotDto;
import com.creneaulibre.backend.dto.SlotOfferDto;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.security.AdminAccounts;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SlotService {

    static final Duration OFFER_VALIDITY = Duration.ofMinutes(30);

    private final ClinicRepository clinics;
    private final SlotRepository slots;
    private final ServiceRepository services;
    private final SlotOfferRepository offers;
    private final OfferEligibility eligibility;
    private final PublicLinks links;
    private final OfferCreator creator;
    private final OfferExpirationService waves;
    private final AuditService audit;
    private final Clock clock;
    private final AdminAccounts adminAccounts;

    public SlotService(ClinicRepository clinics, SlotRepository slots, ServiceRepository services,
            SlotOfferRepository offers, OfferEligibility eligibility, PublicLinks links,
            OfferCreator creator, OfferExpirationService waves, AuditService audit, Clock clock,
            AdminAccounts adminAccounts) {
        this.adminAccounts = adminAccounts;
        this.clinics = clinics;
        this.slots = slots;
        this.services = services;
        this.offers = offers;
        this.eligibility = eligibility;
        this.links = links;
        this.creator = creator;
        this.waves = waves;
        this.audit = audit;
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
        Slot slot = slots.save(new Slot(
                service.getClinic(),
                service,
                request.practitionerName(),
                request.startsAt(),
                request.endsAt(),
                SlotStatus.BOOKED));
        audit.record(clinicId, AuditAction.SLOT_CREATED, AuditEntityType.SLOT, slot.getId(), Map.of(
                "serviceId", service.getId(),
                "startsAt", slot.getStartsAt(),
                "practitionerName", slot.getPractitionerName()));
        return SlotDto.from(slot);
    }

    /**
     * Patients that {@link #cancel} would notify if it was called now. Purely informational: nothing is locked nor
     * changed, and neither the status of the slot nor the subscription is checked.
     */
    @Transactional(readOnly = true)
    public CancelPreviewResponse previewCancel(Long clinicId, Long slotId) {
        Slot slot = slots.findByIdAndClinicId(slotId, clinicId).orElseThrow(() ->
                ApiException.notFound("Créneau introuvable."));
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        return eligibility.preview(slot, waves.getWaveSize(), now);
    }

    /**
     * Frees a booked slot and creates one offer per patient waiting for the same service. Reserved to clinics with a
     * subscription or a running trial, which is checked first, whatever the slot. Admin accounts are exempt.
     *
     * <p>Patients who already received an offer for this slot, whatever the status of that offer, are excluded: same
     * behaviour as {@link #previewCancel}.
     *
     * <p>A demo clinic gets the same offers, but nothing is sent to the patients.
     *
     * <p>The lock on the slot serializes concurrent cancellations: the second one finds it already OPEN.
     * Same locking order (slot, then entries) and same isolation as {@link SlotClaimService}.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CancelSlotResponse cancel(Long clinicId, Long slotId) {
        Clinic clinic = clinics.findById(clinicId).orElseThrow(() -> ApiException.notFound("Clinique introuvable."));
        if (!clinic.isSubscribedAt(clock.instant()) && !adminAccounts.isAdminAccount(clinic)) {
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
        List<WaitlistEntry> waiting = eligibility.findForUpdate(slot, now);
        creator.offer(slot, waiting, now);
        audit.record(clinicId, AuditAction.SLOT_CANCELLED, AuditEntityType.SLOT, slotId,
                Map.of("offersCreated", waiting.size()));
        return new CancelSlotResponse(SlotDto.from(slot), waiting.size());
    }
}
