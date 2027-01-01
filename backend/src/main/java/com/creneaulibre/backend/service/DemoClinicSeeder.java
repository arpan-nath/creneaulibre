package com.creneaulibre.backend.service;

import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.ConsentSource;
import com.creneaulibre.backend.domain.ConsentTexts;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Service;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.User;
import com.creneaulibre.backend.domain.UserRole;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.UserRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Fills a new clinic with fictitious data for the public demo. All the patients have a reserved .example address. */
@Component
public class DemoClinicSeeder {

    private static final String CLINIC_NAME = "Clinique Dentaire Saint-Laurent (Démo)";
    private static final String CLINIC_ADDRESS = "1420, boul. Saint-Martin Ouest, bureau 204, Laval (QC)";
    private static final String CLINIC_PHONE = "450-555-0194";
    private static final String EMAIL_DOMAIN = "@demo.creneaulibre.ca";

    private final ClinicRepository clinics;
    private final UserRepository users;
    private final ServiceRepository services;
    private final WaitlistEntryRepository entries;
    private final SlotRepository slots;
    private final SlotOfferRepository offers;
    private final PasswordEncoder passwordEncoder;
    private final DemoSessionCounter demoSessions;
    private final Clock clock;

    public DemoClinicSeeder(ClinicRepository clinics, UserRepository users, ServiceRepository services,
            WaitlistEntryRepository entries, SlotRepository slots, SlotOfferRepository offers,
            PasswordEncoder passwordEncoder, DemoSessionCounter demoSessions, Clock clock) {
        this.clinics = clinics;
        this.users = users;
        this.services = services;
        this.entries = entries;
        this.slots = slots;
        this.offers = offers;
        this.passwordEncoder = passwordEncoder;
        this.demoSessions = demoSessions;
        this.clock = clock;
    }

    /**
     * Creates the clinic, its OWNER and all its data, and counts the demo session: all or nothing.
     *
     * @param id makes the slug and the email unique
     * @return the OWNER, whose password is random and never disclosed
     * @throws org.springframework.dao.DataIntegrityViolationException if the id is already taken
     */
    @Transactional
    public User create(String id) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        String slug = "demo-" + id;
        String email = slug + EMAIL_DOMAIN;

        Clinic clinic = new Clinic(CLINIC_NAME, slug, email);
        clinic.setDemo(true);
        clinic.updateContact(CLINIC_ADDRESS, CLINIC_PHONE);
        clinic.setCalendarFeedToken(RandomTokens.next());
        clinic.startTrial(now.plus(AuthService.TRIAL_DURATION));
        clinic = clinics.saveAndFlush(clinic);
        User owner = users.saveAndFlush(
                new User(clinic, email, passwordEncoder.encode(RandomTokens.next()), UserRole.OWNER));

        Service cleaning = services.save(new Service(clinic, "Nettoyage & examen dentaire", 60, 12_500));
        Service emergency = services.save(new Service(clinic, "Urgence / douleur dentaire", 30, 9_500));
        Service whitening = services.save(new Service(clinic, "Blanchiment express", 45, 18_000));

        entry(cleaning, "Marie-Ève Tremblay", "marie-eve.tremblay@courriel.example", now.minus(Duration.ofDays(6)));
        entry(emergency, "Jean-François Gagnon", "jf.gagnon@courriel.example", now.minus(Duration.ofDays(4)));
        entry(cleaning, "Amélie Bouchard", "amelie.bouchard@courriel.example", now.minus(Duration.ofDays(3)));
        entry(whitening, "Mathieu Côté", "mathieu.cote@courriel.example", now.minus(Duration.ofDays(1)));
        entry(emergency, "Nguyen Thi Lan", "lan.nguyen@courriel.example", now.minus(Duration.ofHours(5)));

        claimedSlot(cleaning, "Dre Isabelle Lavoie", LocalTime.of(9, 0),
                "Geneviève Pelletier", "genevieve.pelletier@courriel.example", now, Duration.ofDays(9));
        claimedSlot(emergency, "Dr Olivier Bergeron", LocalTime.of(11, 0),
                "Samuel Fortin", "samuel.fortin@courriel.example", now, Duration.ofDays(5));
        claimedSlot(whitening, "Dre Isabelle Lavoie", LocalTime.of(14, 0),
                "Catherine Ouellet", "catherine.ouellet@courriel.example", now, Duration.ofDays(2));

        LocalDate today = LocalDate.ofInstant(now, zoneOf(clinic));
        slot(cleaning, "Dre Isabelle Lavoie", today.plusDays(1), LocalTime.of(10, 0));
        slot(emergency, "Dr Olivier Bergeron", today.plusDays(3), LocalTime.of(13, 30));

        // Last, since it locks the row of the day, shared by all the demos, until the end of the transaction.
        demoSessions.increment();
        return owner;
    }

    /**
     * Slot freed then claimed through an offer, the day before the appointment. The claim is brought back into the
     * current UTC month, on which the billing summary is based, when the month has only just begun.
     */
    private void claimedSlot(Service service, String practitioner, LocalTime startsAt, String patientName,
            String patientEmail, Instant now, Duration claimedAgo) {
        Instant monthStart = YearMonth.from(now.atOffset(ZoneOffset.UTC)).atDay(1).atStartOfDay()
                .toInstant(ZoneOffset.UTC);
        Instant claimedAt = now.minus(claimedAgo);
        if (claimedAt.isBefore(monthStart)) {
            claimedAt = monthStart;
        }
        Instant sentAt = claimedAt.minus(Duration.ofMinutes(8));

        WaitlistEntry entry = entry(service, patientName, patientEmail, sentAt.minus(Duration.ofDays(3)));
        LocalDate claimDay = LocalDate.ofInstant(claimedAt, zoneOf(service.getClinic()));
        Slot slot = slot(service, practitioner, claimDay.plusDays(1), startsAt);
        SlotOffer offer = new SlotOffer(slot, entry, RandomTokens.next(), OfferStatus.PENDING,
                sentAt.plus(SlotService.OFFER_VALIDITY), sentAt);
        slot.claimBy(entry);
        offer.markClaimed(claimedAt);
        entry.markClaimed();
        offers.save(offer);
    }

    /** Patient waiting since the given date, when they also gave their consent. */
    private WaitlistEntry entry(Service service, String patientName, String patientEmail, Instant createdAt) {
        WaitlistEntry entry = new WaitlistEntry(service.getClinic(), service, patientName, patientEmail, null,
                NotifyChannel.EMAIL, createdAt, RandomTokens.next());
        entry.recordConsent(ContactChannel.EMAIL, ConsentSource.PATIENT_FORM, ConsentTexts.CURRENT_VERSION, null,
                createdAt);
        return entries.save(entry);
    }

    /** OPEN slot, at the local time of the clinic. */
    private Slot slot(Service service, String practitioner, LocalDate day, LocalTime time) {
        Instant startsAt = day.atTime(time).atZone(zoneOf(service.getClinic())).toInstant();
        return slots.save(new Slot(service.getClinic(), service, practitioner, startsAt,
                startsAt.plus(Duration.ofMinutes(service.getDurationMinutes())), SlotStatus.OPEN));
    }

    private static ZoneId zoneOf(Clinic clinic) {
        return ZoneId.of(clinic.getTimezone());
    }
}
