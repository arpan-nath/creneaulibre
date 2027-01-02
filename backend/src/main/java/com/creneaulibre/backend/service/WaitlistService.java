package com.creneaulibre.backend.service;

import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.AuditAction;
import com.creneaulibre.backend.domain.AuditEntityType;
import com.creneaulibre.backend.domain.ChannelConsentStatus;
import com.creneaulibre.backend.domain.ConsentSource;
import com.creneaulibre.backend.domain.ConsentTexts;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.domain.WaitlistStatus;
import com.creneaulibre.backend.dto.AttestConsentRequest;
import com.creneaulibre.backend.dto.CreateWaitlistEntryRequest;
import com.creneaulibre.backend.dto.WaitlistEntryDto;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class WaitlistService {

    private static final int MAX_CANCEL_ATTEMPTS = 5;

    private final ServiceRepository services;
    private final SlotRepository slots;
    private final SlotOfferRepository offers;
    private final WaitlistEntryRepository entries;
    private final ContactOptOuts optOuts;
    private final SignedInUser signedInUser;
    private final AuditService audit;
    private final Clock clock;
    private final TransactionTemplate readCommitted;

    public WaitlistService(ServiceRepository services, SlotRepository slots, SlotOfferRepository offers,
            WaitlistEntryRepository entries, ContactOptOuts optOuts, SignedInUser signedInUser,
            AuditService audit, Clock clock,
            PlatformTransactionManager transactionManager) {
        this.services = services;
        this.slots = slots;
        this.offers = offers;
        this.entries = entries;
        this.optOuts = optOuts;
        this.signedInUser = signedInUser;
        this.audit = audit;
        this.clock = clock;
        this.readCommitted = new TransactionTemplate(transactionManager);
        this.readCommitted.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Transactional(readOnly = true)
    public List<WaitlistEntryDto> list(Long clinicId) {
        return optOuts.toDtos(entries.findByClinicIdOrderByCreatedAtAscIdAsc(clinicId));
    }

    /**
     * Adds a patient whose consent is attested by the clinic, for each contact entered. An earlier opt-out of these
     * contacts in the clinic still applies.          * contacts in the clinic still applies. That of an SMS in another clinic is shown as UNAVAILABLE: see {@link ContactOptOuts}.
     */
    @Transactional
    public WaitlistEntryDto create(Long clinicId, CreateWaitlistEntryRequest request) {
        ContactValidation.requireValid(request.patientEmail(), request.patientPhone());
        if (!request.attestsEveryContact()) {
            throw ApiException.consentRequired();
        }
        var service = services.findByIdAndClinicId(request.serviceId(), clinicId)
                .orElseThrow(ApiException::serviceNotFound);
        Instant now = clock.instant();
        WaitlistEntry entry = new WaitlistEntry(
                service.getClinic(),
                service,
                request.patientName(),
                request.patientEmail(),
                request.normalizedPhone(),
                request.notifyChannel(),
                now,
                RandomTokens.next());
        List<ContactChannel> channels = Arrays.stream(ContactChannel.values())
                .filter(channel -> entry.contact(channel) != null).toList();
        channels.forEach(channel -> recordAttestation(entry, channel, now));
        optOuts.applyTo(entry, now);
        entries.save(entry);
        audit.record(clinicId, AuditAction.WAITLIST_CONSENT_RECORDED, AuditEntityType.WAITLIST_ENTRY, entry.getId(),
                Map.of("serviceId", service.getId(),
                        "consentSource", ConsentSource.CLINIC_ATTESTED,
                        "consentTextVersion", ConsentTexts.CURRENT_VERSION,
                        "channels", channels));
        return optOuts.toDto(entry);
    }

    /**
     * Records the consent that the clinic attests for a patient already on the list. Never cancels an opt-out: only
     * the patient can. READ_COMMITTED, so that an opt-out committed while waiting for the lock is seen.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WaitlistEntryDto attestConsent(Long clinicId, Long entryId, AttestConsentRequest request) {
        if (!Boolean.TRUE.equals(request.consentAttested())) {
            throw ApiException.consentRequired();
        }
        if (!entries.existsByIdAndClinicId(entryId, clinicId)) {
            throw entryNotFound();
        }
        WaitlistEntry entry = entries.findAllByIdForUpdate(List.of(entryId)).stream().findFirst()
                .orElseThrow(WaitlistService::entryNotFound);
        ContactChannel channel = request.channel();
        if (entry.isClosed()) {
            throw entryClosed();
        }
        ChannelConsentStatus status = entry.consentStatus(channel);
        if (status == ChannelConsentStatus.NOT_PROVIDED) {
            throw new ApiException(HttpStatus.CONFLICT, "CONTACT_NOT_PROVIDED",
                    "Cette inscription n'a pas de coordonnée pour ce canal.");
        }
        // Entries stored before the contacts were validated may hold anything.
        ContactValidation.requireValid(channel, entry.contact(channel));
        ChannelConsentStatus visible = optOuts.visibleStatus(entry, channel);
        if (visible == ChannelConsentStatus.OPTED_OUT) {
            throw new ApiException(HttpStatus.CONFLICT, "CHANNEL_OPTED_OUT",
                    "Ce patient s'est désinscrit de ce canal. Lui seul peut le réactiver.");
        }
        if (visible == ChannelConsentStatus.UNAVAILABLE) {
            // Neither the reason nor another clinic.
            throw new ApiException(HttpStatus.CONFLICT, "CHANNEL_UNAVAILABLE",
                    "Ce canal n'est pas disponible pour cette inscription.");
        }
        recordAttestation(entry, channel, clock.instant());
        audit.record(clinicId, AuditAction.WAITLIST_CONSENT_ATTESTED, AuditEntityType.WAITLIST_ENTRY, entryId,
                Map.of("channel", channel,
                        "consentSource", ConsentSource.CLINIC_ATTESTED,
                        "consentTextVersion", ConsentTexts.CURRENT_VERSION));
        return optOuts.toDto(entry);
    }

    private void recordAttestation(WaitlistEntry entry, ContactChannel channel, Instant now) {
        entry.attestConsent(channel, ConsentTexts.CURRENT_VERSION,
                signedInUser.find().map(User::getId).orElse(null), now);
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
            throw entryClosed();
        }
        pending.forEach(SlotOffer::expire);
        WaitlistStatus previousStatus = entry.getStatus();
        entry.cancel();
        entry.eraseContactDetails();
        entries.flush();
        entries.replaceUnsubscribeToken(entryId, newUnsubscribeToken());
        // Offre créée avant l'obtention du verrou sur l'entrée : son créneau n'est pas verrouillé, il faut reprendre.
        if (!offers.findEntryIdsWithPendingOffer(List.of(entryId)).isEmpty()) {
            throw new ConcurrencyFailureException("Offre créée pendant l'annulation de l'inscription " + entryId);
        }
        // In the transaction of this attempt: those that are retried leave no log.
        audit.record(clinicId, AuditAction.WAITLIST_ENTRY_DELETED, AuditEntityType.WAITLIST_ENTRY, entryId,
                Map.of("serviceId", entry.getService().getId(), "previousStatus", previousStatus));
        return optOuts.toDto(entry);
    }

    private static ApiException entryClosed() {
        return new ApiException(HttpStatus.CONFLICT, "WAITLIST_ENTRY_INELIGIBLE",
                "Cette inscription a déjà été annulée ou a déjà obtenu un créneau.");
    }

    private static ApiException entryNotFound() {
        return ApiException.notFound("Inscription introuvable.");
    }

    private static String newUnsubscribeToken() {
        byte[] bytes = new byte[32];
        new java.security.SecureRandom().nextBytes(bytes);
        return java.util.HexFormat.of().formatHex(bytes);
    }
}
