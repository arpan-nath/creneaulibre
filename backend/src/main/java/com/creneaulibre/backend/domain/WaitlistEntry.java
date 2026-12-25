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
import jakarta.persistence.PrePersist;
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

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected WaitlistEntry() {
    }

    public WaitlistEntry(
            Clinic clinic,
            Service service,
            String patientName,
            String patientEmail,
            String patientPhone,
            NotifyChannel notifyChannel) {
        this.clinic = clinic;
        this.service = service;
        this.patientName = patientName;
        this.patientEmail = patientEmail;
        this.patientPhone = patientPhone;
        this.notifyChannel = notifyChannel;
    }

    /** Tronquée à la seconde, comme la colonne : la valeur renvoyée à la création est celle relue ensuite. */
    @PrePersist
    void setCreationDate() {
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    }

    public void markNotified() {
        this.status = WaitlistStatus.NOTIFIED;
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

    public Instant getCreatedAt() {
        return createdAt;
    }
}
