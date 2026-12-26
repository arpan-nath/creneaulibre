package com.creneaulibre.backend.calendar;

import com.creneaulibre.backend.domain.AuditAction;
import com.creneaulibre.backend.domain.AuditEntityType;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.dto.CalendarResponse;
import com.creneaulibre.backend.dto.ImportIcsRequest;
import com.creneaulibre.backend.dto.ImportIcsResponse;
import com.creneaulibre.backend.dto.SlotDto;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.SlotRepository.Appointment;
import com.creneaulibre.backend.service.ApiException;
import com.creneaulibre.backend.service.AuditService;
import com.creneaulibre.backend.service.RandomTokens;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Exchanges with other calendars: subscribable feed of the slots, and import of appointments. */
@Service
public class CalendarService {

    private static final Set<SlotStatus> PUBLISHED =
            EnumSet.of(SlotStatus.BOOKED, SlotStatus.OPEN, SlotStatus.CLAIMED);

    /** Size of the column slots.practitioner_name. */
    private static final int MAX_NAME_LENGTH = 150;

    private final ClinicRepository clinics;
    private final ServiceRepository services;
    private final SlotRepository slots;
    private final SlotOfferRepository offers;
    private final AuditService audit;
    private final Clock clock;
    private final String feedBaseUrl;

    public CalendarService(ClinicRepository clinics, ServiceRepository services, SlotRepository slots,
            SlotOfferRepository offers, AuditService audit, Clock clock,
            @Value("${app.api-public-base-url}") String apiBaseUrl) {
        this.clinics = clinics;
        this.services = services;
        this.slots = slots;
        this.offers = offers;
        this.audit = audit;
        this.clock = clock;
        this.feedBaseUrl = apiBaseUrl.strip().replaceAll("/+$", "") + "/api/public/calendar/";
    }

    /** Generates the token of clinics created before v1.5. The lock gives the same one to simultaneous readers. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CalendarResponse get(Long clinicId) {
        Clinic clinic = lock(clinicId);
        if (clinic.getCalendarFeedToken() == null) {
            clinic.setCalendarFeedToken(RandomTokens.next());
        }
        return toResponse(clinic);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CalendarResponse rotateToken(Long clinicId) {
        Clinic clinic = lock(clinicId);
        clinic.setCalendarFeedToken(RandomTokens.next());
        return toResponse(clinic);
    }

    /** @return the RFC 5545 calendar */
    @Transactional(readOnly = true)
    public String feed(String token) {
        Clinic clinic = clinics.findByCalendarFeedToken(token)
                .orElseThrow(() -> ApiException.notFound("Calendrier introuvable."));
        return IcsWriter.write(clinic, slots.findWithServiceByStatus(clinic.getId(), PUBLISHED), clock.instant());
    }

    /**
     * Appointment of the patient who claimed the slot with this offer. The status is the stored one, which is only
     * CLAIMED for the winning offer.
     *
     * @return the RFC 5545 calendar
     */
    @Transactional(readOnly = true)
    public String claimedAppointment(String offerToken) {
        SlotOffer offer = offers.findDetailsByToken(offerToken)
                .orElseThrow(() -> ApiException.notFound("Offre introuvable."));
        if (offer.getStatus() != OfferStatus.CLAIMED) {
            throw new ApiException(HttpStatus.CONFLICT, "OFFER_NOT_CLAIMED",
                    "Le rendez-vous n'est disponible qu'une fois le créneau réclamé avec cette offre.");
        }
        return IcsWriter.writeAppointment(offer, clock.instant());
    }

    /**
     * Creates a BOOKED slot for each future event, all or nothing. Slots of any status count as duplicates: importing
     * the same file again must not book a slot that was freed in the meantime.
     *
     * <p>The lock on the service serializes its imports: the second of two identical ones only finds duplicates. This
     * requires READ_COMMITTED, for the slots to be read as they are once the lock is obtained.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ImportIcsResponse importIcs(Long clinicId, ImportIcsRequest request) {
        var service = services.findByIdAndClinicIdForUpdate(request.serviceId(), clinicId)
                .orElseThrow(() -> ApiException.notFound("Service introuvable."));
        Clinic clinic = service.getClinic();
        List<IcsEvent> events = IcsParser.parse(request.icsContent(), ZoneId.of(clinic.getTimezone()))
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                        "Requête invalide : le contenu n'est pas un calendrier iCalendar (.ics) complet."));

        Instant now = clock.instant();
        // Compared in Java, because equality of names in SQL depends on the collation of the database.
        Set<Appointment> known = new HashSet<>(slots.findAppointmentsAfter(clinicId, service.getId(), now));
        List<Slot> created = new ArrayList<>();
        int duplicates = 0;
        int past = 0;
        for (IcsEvent event : events) {
            if (!event.startsAt().isAfter(now)) {
                past++;
                continue;
            }
            String practitioner = request.practitionerName() != null
                    ? request.practitionerName()
                    : toName(event.summary());
            if (practitioner.isEmpty()) {
                continue;
            }
            if (!known.add(new Appointment(practitioner, event.startsAt(), event.endsAt()))) {
                duplicates++;
                continue;
            }
            created.add(new Slot(
                    clinic, service, practitioner, event.startsAt(), event.endsAt(), SlotStatus.BOOKED));
        }
        List<SlotDto> imported = slots.saveAll(created).stream().map(SlotDto::from).toList();
        // Without the practitioner: taken from the title of the event, it may be the name or the phone of a patient.
        imported.forEach(slot -> audit.record(clinicId, AuditAction.SLOT_CREATED, AuditEntityType.SLOT, slot.id(),
                Map.of("source", "ICS_IMPORT", "serviceId", service.getId(), "startsAt", slot.startsAt())));
        return new ImportIcsResponse(imported.size(), duplicates, past, imported);
    }

    /** On a single line, and short enough for the column; empty if there is nothing to display. */
    private static String toName(String summary) {
        if (summary == null) {
            return "";
        }
        String name = summary.replaceAll("[\\s\\p{Cntrl}]+", " ").strip();
        if (name.length() <= MAX_NAME_LENGTH) {
            return name;
        }
        // Never cuts a surrogate pair, such as an emoji, in two.
        int end = Character.isHighSurrogate(name.charAt(MAX_NAME_LENGTH - 1)) ? MAX_NAME_LENGTH - 1 : MAX_NAME_LENGTH;
        return name.substring(0, end).strip();
    }

    private Clinic lock(Long clinicId) {
        return clinics.findByIdForUpdate(clinicId)
                .orElseThrow(() -> ApiException.notFound("Clinique introuvable."));
    }

    private CalendarResponse toResponse(Clinic clinic) {
        String token = clinic.getCalendarFeedToken();
        return new CalendarResponse(feedBaseUrl + token + ".ics", token, clinic.getTimezone());
    }
}
