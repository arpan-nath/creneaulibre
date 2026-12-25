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
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "waitlist_entries")
public class WaitlistEntry {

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
    private String patientName;

    private String patientEmail;

    @Column(length = 32)
    private String patientPhone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotifyChannel notifyChannel = NotifyChannel.EMAIL;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private WaitlistStatus status = WaitlistStatus.WAITING;

    /** Proof of consent (CASL, Law 25) given by the patient on self-signup; null if the clinic made the entry. */
    private Instant consentGivenAt;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected WaitlistEntry() {
    }

    /** @param createdAt tronquée à la seconde, comme la colonne : la valeur renvoyée est celle relue ensuite */
    public WaitlistEntry(
            Clinic clinic,
            Service service,
            String patientName,
            String patientEmail,
            String patientPhone,
            NotifyChannel notifyChannel,
            Instant createdAt) {
        this.clinic = clinic;
        this.service = service;
        this.patientName = patientName;
        this.patientEmail = patientEmail;
        this.patientPhone = patientPhone;
        this.notifyChannel = notifyChannel;
        this.createdAt = createdAt.truncatedTo(ChronoUnit.SECONDS);
    }

    /** @param givenAt truncated to the second, like the column */
    public void recordConsent(Instant givenAt) {
        this.consentGivenAt = givenAt.truncatedTo(ChronoUnit.SECONDS);
    }

    public void markNotified() {
        this.status = WaitlistStatus.NOTIFIED;
    }

    /** De nouveau éligible aux prochains créneaux ; sans effet sur une inscription close ou déjà en attente. */
    public void requeue() {
        if (status == WaitlistStatus.NOTIFIED) {
            this.status = WaitlistStatus.WAITING;
        }
    }

    /** À appeler avec la ligne verrouillée. */
    public void cancel() {
        if (isClosed()) {
            throw new IllegalStateException("Inscription déjà close, statut : " + status);
        }
        this.status = WaitlistStatus.CANCELLED;
    }

    /** Ni réclamation ni annulation possibles. */
    public boolean isClosed() {
        return status == WaitlistStatus.CLAIMED || status == WaitlistStatus.CANCELLED;
    }

    public void markClaimed() {
        this.status = WaitlistStatus.CLAIMED;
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

    public String getPatientName() {
        return patientName;
    }

    public String getPatientEmail() {
        return patientEmail;
    }

    public String getPatientPhone() {
        return patientPhone;
    }

    public NotifyChannel getNotifyChannel() {
        return notifyChannel;
    }

    public WaitlistStatus getStatus() {
        return status;
    }

    public Instant getConsentGivenAt() {
        return consentGivenAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
