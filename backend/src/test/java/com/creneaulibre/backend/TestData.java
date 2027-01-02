package com.creneaulibre.backend;

import static com.creneaulibre.backend.FixedClockConfig.NOW;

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
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.domain.WaitlistStatus;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.SlotRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.jdbc.core.JdbcTemplate;

/** Jeux de données validés (commit) en base : les tests n'ouvrent pas de transaction englobante. */
@TestComponent
public class TestData {

    public static final Instant STARTS_AT = Instant.parse("2027-01-15T14:30:00Z");

    private final ClinicRepository clinics;
    private final ServiceRepository services;
    private final WaitlistEntryRepository entries;
    private final SlotRepository slots;
    private final SlotOfferRepository offers;
    private final JdbcTemplate jdbc;

    public TestData(ClinicRepository clinics, ServiceRepository services, WaitlistEntryRepository entries,
            SlotRepository slots, SlotOfferRepository offers, JdbcTemplate jdbc) {
        this.clinics = clinics;
        this.services = services;
        this.entries = entries;
        this.slots = slots;
        this.offers = offers;
        this.jdbc = jdbc;
    }

    /**
     * ON DELETE CASCADE empties all the other tables, except the demo counts, which refer to no clinic, and the stripes of
     * contact_send_locks, which must stay: they are created by the migration only. The offers, slots and entries go
     * first, as in DemoClinicCleanupService: from a clinic alone, the cascades of MySQL 9.7 can
     * leave some of them behind (docs/decisions.md).
     */
    public void clear() {
        jdbc.update("DELETE FROM contact_suppressions");
        jdbc.update("DELETE FROM inbound_opt_outs");
        jdbc.update("DELETE FROM slot_offers");
        jdbc.update("DELETE FROM slots");
        jdbc.update("DELETE FROM waitlist_entries");
        jdbc.update("DELETE FROM clinics");
        jdbc.update("DELETE FROM demo_session_daily");
    }

    public Slot slot(SlotStatus status) {
        return slot(status, STARTS_AT);
    }

    public Slot slot(SlotStatus status, Instant startsAt) {
        Clinic clinic = new Clinic("Clinique Rosemont", "rosemont", "admin@rosemont.ca");
        // Without a running trial, cancelling a slot would be refused (402).
        clinic.startTrial(NOW.plus(14, ChronoUnit.DAYS));
        clinic = clinics.save(clinic);
        Service service = services.save(new Service(clinic, "Nettoyage dentaire", 30));
        return slots.save(new Slot(
                clinic, service, "Dr. Tremblay", startsAt, startsAt.plus(Duration.ofMinutes(30)), status));
    }

    /** Créneau d'une clinique déjà inscrite, par exemple par l'API. */
    public Slot slotOf(long clinicId, long serviceId, SlotStatus status) {
        return slots.save(new Slot(clinics.findById(clinicId).orElseThrow(), services.findById(serviceId).orElseThrow(),
                "Dr. Tremblay", STARTS_AT, STARTS_AT.plus(Duration.ofMinutes(30)), status));
    }

    public SlotOffer pendingOffer(Slot slot, String patientName) {
        return offer(slot, patientName, OfferStatus.PENDING, NOW.plus(Duration.ofMinutes(15)));
    }

    public SlotOffer offer(Slot slot, String patientName, OfferStatus status, Instant expiresAt) {
        WaitlistEntry entry = entries.save(consentingEntry(slot.getClinic(), slot.getService(), patientName,
                "patient@example.com", null, NotifyChannel.EMAIL, NOW));
        return offer(slot, entry, status, expiresAt);
    }

    public SlotOffer offer(Slot slot, WaitlistEntry entry, OfferStatus status, Instant expiresAt) {
        return offers.save(new SlotOffer(slot, entry, newToken(), status, expiresAt, NOW.minusSeconds(60)));
    }

    /** Entry of the public form, not saved, whose patient consented for each contact given. */
    public static WaitlistEntry consentingEntry(Clinic clinic, Service service, String patientName, String email,
            String phone, NotifyChannel channel, Instant createdAt) {
        WaitlistEntry entry =
                new WaitlistEntry(clinic, service, patientName, email, phone, channel, createdAt, newToken());
        for (ContactChannel contact : ContactChannel.values()) {
            if (entry.contact(contact) != null) {
                entry.recordConsent(
                        contact, ConsentSource.PATIENT_FORM, ConsentTexts.CURRENT_VERSION, null, createdAt);
            }
        }
        return entry;
    }

    /** Autre créneau de la même clinique et du même service. */
    public Slot anotherSlot(Slot slot, SlotStatus status) {
        return anotherSlot(slot, status, slot.getStartsAt());
    }

    public Slot anotherSlot(Slot slot, SlotStatus status, Instant startsAt) {
        return slots.save(new Slot(slot.getClinic(), slot.getService(), "Dr. Roy",
                startsAt, startsAt.plus(Duration.ofMinutes(30)), status));
    }

    public void setEntryStatus(SlotOffer offer, WaitlistStatus status) {
        jdbc.update("UPDATE waitlist_entries SET status = ? WHERE id = ?",
                status.name(), offer.getWaitlistEntry().getId());
    }

    public static String newToken() {
        return (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");
    }
}
