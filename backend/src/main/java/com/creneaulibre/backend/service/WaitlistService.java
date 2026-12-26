package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.AuditAction;
import com.creneaulibre.backend.domain.AuditEntityType;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.domain.WaitlistStatus;
import com.creneaulibre.backend.dto.CreateWaitlistEntryRequest;
import com.creneaulibre.backend.dto.WaitlistEntryDto;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class WaitlistService {

    private static final int MAX_CANCEL_ATTEMPTS = 5;

    private final ServiceRepository services;
    private final SlotRepository slots;
    private final SlotOfferRepository offers;
    private final WaitlistEntryRepository entries;
    private final AuditService audit;
    private final Clock clock;
    private final TransactionTemplate readCommitted;

    public WaitlistService(ServiceRepository services, SlotRepository slots, SlotOfferRepository offers,
            WaitlistEntryRepository entries, AuditService audit, Clock clock,
            PlatformTransactionManager transactionManager) {
        this.services = services;
        this.slots = slots;
        this.offers = offers;
        this.entries = entries;
        this.audit = audit;
        this.clock = clock;
        this.readCommitted = new TransactionTemplate(transactionManager);
        this.readCommitted.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Transactional(readOnly = true)
    public List<WaitlistEntryDto> list(Long clinicId) {
        return entries.findByClinicIdOrderByCreatedAtAscIdAsc(clinicId).stream()
                .map(WaitlistEntryDto::from)
                .toList();
    }

    @Transactional
    public WaitlistEntryDto create(Long clinicId, CreateWaitlistEntryRequest request) {
        var service = services.findByIdAndClinicId(request.serviceId(), clinicId)
                .orElseThrow(ApiException::serviceNotFound);
        return WaitlistEntryDto.from(entries.save(new WaitlistEntry(
                service.getClinic(),
                service,
                request.patientName(),
                request.patientEmail(),
                request.normalizedPhone(),
                request.notifyChannel(),
                clock.instant())));
    }

    /**
     * Annule une inscription et expire ses offres PENDING. Atomique face à une réclamation : soit l'inscription est
     * annulée et l'offre expirée, soit le créneau est réclamé et l'annulation refusée.
     *
     * <p>Relancée si une autre transaction s'est interposée ; au dernier échec, le client reçoit 409 CONFLICT.
     */
    public WaitlistEntryDto cancel(Long clinicId, Long entryId) {
        for (int attempt = 1; ; attempt++) {
            try {
                return readCommitted.execute(status -> tryCancel(clinicId, entryId));
            } catch (ConcurrencyFailureException e) {
                if (attempt == MAX_CANCEL_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    /** Même ordre de verrouillage que {@link SlotClaimService#claim} : créneaux, offres, entrée. */
    private WaitlistEntryDto tryCancel(Long clinicId, Long entryId) {
        if (!entries.existsByIdAndClinicId(entryId, clinicId)) {
            throw entryNotFound();
        }
        List<Long> slotIds = offers.findSlotIdsWithPendingOfferTo(entryId);
        List<SlotOffer> pending = List.of();
        if (!slotIds.isEmpty()) {
            slots.findAllByIdForUpdate(slotIds);
            pending = offers.findPendingByEntryIdForUpdate(entryId, slotIds);
        }
        WaitlistEntry entry = entries.findAllByIdForUpdate(List.of(entryId)).stream().findFirst()
                .orElseThrow(WaitlistService::entryNotFound);
        if (entry.isClosed()) {
            throw new ApiException(HttpStatus.CONFLICT, "WAITLIST_ENTRY_INELIGIBLE",
                    "Cette inscription a déjà été annulée ou a déjà obtenu un créneau.");
        }
        pending.forEach(SlotOffer::expire);
        WaitlistStatus previousStatus = entry.getStatus();
        entry.cancel();
        // Offre créée avant l'obtention du verrou sur l'entrée : son créneau n'est pas verrouillé, il faut reprendre.
        if (!offers.findEntryIdsWithPendingOffer(List.of(entryId)).isEmpty()) {
            throw new ConcurrencyFailureException("Offre créée pendant l'annulation de l'inscription " + entryId);
        }
        // In the transaction of this attempt: those that are retried leave no log.
        audit.record(clinicId, AuditAction.WAITLIST_ENTRY_DELETED, AuditEntityType.WAITLIST_ENTRY, entryId,
                Map.of("serviceId", entry.getService().getId(), "previousStatus", previousStatus));
        return WaitlistEntryDto.from(entry);
    }

    private static ApiException entryNotFound() {
        return ApiException.notFound("Inscription introuvable.");
    }
}
