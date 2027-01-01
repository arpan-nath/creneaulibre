package com.creneaulibre.backend.service;

import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.ConsentSource;
import com.creneaulibre.backend.domain.ConsentTexts;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.ContactNormalizer;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.dto.JoinWaitlistRequest;
import com.creneaulibre.backend.dto.JoinWaitlistResponse;
import com.creneaulibre.backend.dto.PublicClinicResponse;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.time.Clock;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Page publique d'une clinique et inscription des patients par eux-mêmes. */
@Service
public class PublicWaitlistService {

    private final ClinicRepository clinics;
    private final ServiceRepository services;
    private final WaitlistEntryRepository entries;
    private final ContactOptOuts optOuts;
    private final Clock clock;

    public PublicWaitlistService(ClinicRepository clinics, ServiceRepository services,
            WaitlistEntryRepository entries, ContactOptOuts optOuts, Clock clock) {
        this.clinics = clinics;
        this.services = services;
        this.entries = entries;
        this.optOuts = optOuts;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PublicClinicResponse getClinic(String slug) {
        Clinic clinic = findClinic(slug);
        return PublicClinicResponse.from(clinic, services.findByClinicIdOrderById(clinic.getId()));
    }

    /**
     * Le verrou sur le service sérialise les inscriptions à sa liste : la seconde de deux demandes identiques voit
     * l'entrée de la première. READ_COMMITTED est nécessaire : en REPEATABLE READ (défaut de MySQL), la recherche de
     * doublon lirait l'instantané pris avant l'attente du verrou.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public JoinWaitlistResponse join(String slug, JoinWaitlistRequest request) {
        ContactValidation.requireValid(request.patientEmail(), request.patientPhone());
        Clinic clinic = findClinic(slug);
        var service = services.findByIdAndClinicIdForUpdate(request.serviceId(), clinic.getId())
                .orElseThrow(() -> ApiException.notFound("Service introuvable."));
        String email = request.patientEmail();
        String phone = request.normalizedPhone();
        // Compared in Java: emails typed by the clinic, and phones stored before v1.4, are not in canonical form.
        boolean alreadyJoined = entries.findActiveContacts(clinic.getId(), service.getId()).stream()
                .anyMatch(contact -> email != null && email.equals(ContactNormalizer.email(contact.email()))
                        || phone != null && phone.equals(ContactNormalizer.phone(contact.phone())));
        if (alreadyJoined) {
            throw new ApiException(HttpStatus.CONFLICT, "WAITLIST_ALREADY_JOINED",
                    "Vous êtes déjà sur la liste d'attente de ce service.");
        }
        Instant now = clock.instant();
        WaitlistEntry entry = new WaitlistEntry(
                clinic, service, request.patientName(), email, phone, request.notifyChannel(), now,
                RandomTokens.next());
        // Validation has already refused requests without consent, which only covers the chosen channels.
        if (request.notifyChannel() != NotifyChannel.EMAIL) {
            recordConsent(entry, ContactChannel.SMS, now);
        }
        if (request.notifyChannel() != NotifyChannel.SMS) {
            recordConsent(entry, ContactChannel.EMAIL, now);
        }
        // Anyone can type the contact of somebody else: this form never cancels an opt-out. Those of the other clinics
        // are not copied, but still block the SMS.
        optOuts.applyTo(entry, now);
        return JoinWaitlistResponse.from(entries.save(entry));
    }

    private static void recordConsent(WaitlistEntry entry, ContactChannel channel, Instant now) {
        entry.recordConsent(channel, ConsentSource.PATIENT_FORM, ConsentTexts.CURRENT_VERSION, null, now);
    }

    private Clinic findClinic(String slug) {
        return clinics.findBySlug(slug).orElseThrow(() -> ApiException.notFound("Clinique introuvable."));
    }
}
