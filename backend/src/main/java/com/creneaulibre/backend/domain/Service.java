package com.creneaulibre.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "services")
public class Service {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "clinic_id", nullable = false)
    private Clinic clinic;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false)
    private int durationMinutes = 30;

    /** Null when the clinic did not give a price. */
    private Integer priceCents;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected Service() {
    }

    public Service(Clinic clinic, String name, int durationMinutes) {
        this(clinic, name, durationMinutes, null);
    }

    /** @param priceCents null if unknown */
    public Service(Clinic clinic, String name, int durationMinutes, Integer priceCents) {
        this.clinic = clinic;
        this.name = name;
        this.durationMinutes = durationMinutes;
        this.priceCents = priceCents;
    }

    /** @param priceCents null if unknown */
    public void update(String name, int durationMinutes, Integer priceCents) {
        this.name = name;
        this.durationMinutes = durationMinutes;
        this.priceCents = priceCents;
    }

    public Long getId() {
        return id;
    }

    public Clinic getClinic() {
        return clinic;
    }

    public String getName() {
        return name;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }

    public Integer getPriceCents() {
        return priceCents;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
