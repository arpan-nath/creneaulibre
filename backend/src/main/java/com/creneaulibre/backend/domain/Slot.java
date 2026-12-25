package com.creneaulibre.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "slots")
public class Slot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "clinic_id", nullable = false)
    private Clinic clinic;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "service_id", nullable = false)
    private Service service;

    @Column(nullable = false, length = 150)
    private String practitionerName;

    @Column(nullable = false)
    private Instant startsAt;

    @Column(nullable = false)
    private Instant endsAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SlotStatus status = SlotStatus.BOOKED;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "claimed_by_entry_id")
    private WaitlistEntry claimedByEntry;

    @Version
    @Column(nullable = false)
    private long version;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected Slot() {
    }

    public Slot(
            Clinic clinic,
            Service service,
            String practitionerName,
            Instant startsAt,
            Instant endsAt,
            SlotStatus status) {
        this.clinic = clinic;
        this.service = service;
        this.practitionerName = practitionerName;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.status = status;
    }

    /** Libère un créneau réservé ; à appeler avec la ligne verrouillée. */
    public void open() {
        if (status != SlotStatus.BOOKED) {
            throw new IllegalStateException("Créneau non annulable, statut : " + status);
        }
        this.status = SlotStatus.OPEN;
    }

    /** Ferme un créneau commencé sans avoir été réclamé ; à appeler avec la ligne verrouillée. */
    public void expire() {
        if (status != SlotStatus.OPEN) {
            throw new IllegalStateException("Seul un créneau ouvert expire, statut : " + status);
        }
        this.status = SlotStatus.EXPIRED;
    }

    public boolean hasStartedAt(Instant now) {
        return !now.isBefore(startsAt);
    }

    /** À appeler avec la ligne verrouillée (voir SlotRepository#findByIdForUpdate). */
    public void claimBy(WaitlistEntry entry) {
        if (status != SlotStatus.OPEN) {
            throw new IllegalStateException("Créneau non réclamable, statut : " + status);
        }
        this.status = SlotStatus.CLAIMED;
        this.claimedByEntry = entry;
    }

    public Long getId() {
        return id;
    }

    public Clinic getClinic() {
        return clinic;
    }

    public Service getService() {
        return service;
    }

    public String getPractitionerName() {
        return practitionerName;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public SlotStatus getStatus() {
        return status;
    }

    public WaitlistEntry getClaimedByEntry() {
        return claimedByEntry;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
