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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "slot_offers")
public class SlotOffer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "slot_id", nullable = false)
    private Slot slot;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "waitlist_entry_id", nullable = false)
    private WaitlistEntry waitlistEntry;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, unique = true, length = 64)
    private String token;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OfferStatus status = OfferStatus.PENDING;

    @Column(nullable = false)
    private Instant expiresAt;

    @Column(nullable = false)
    private Instant sentAt;

    private Instant claimedAt;

    protected SlotOffer() {
    }

    public SlotOffer(
            Slot slot,
            WaitlistEntry waitlistEntry,
            String token,
            OfferStatus status,
            Instant expiresAt,
            Instant sentAt) {
        this.slot = slot;
        this.waitlistEntry = waitlistEntry;
        this.token = token;
        this.status = status;
        this.expiresAt = expiresAt;
        this.sentAt = sentAt;
    }

    /**
     * Issue d'une réclamation à l'instant donné, le statut enregistré n'étant mis à jour qu'au passage du job d'expiration.
     * L'ordre est celui du contrat : « déjà pris » l'emporte toujours sur « expiré ».
     */
    public OfferStatus statusAt(Instant now) {
        if (status == OfferStatus.CLAIMED || status == OfferStatus.SUPERSEDED) {
            return status;
        }
        if (slot.getStatus() == SlotStatus.CLAIMED) {
            return OfferStatus.SUPERSEDED;
        }
        if (status == OfferStatus.EXPIRED || isDueAt(now)) {
            return OfferStatus.EXPIRED;
        }
        return OfferStatus.PENDING;
    }

    public void markClaimed(Instant now) {
        this.status = OfferStatus.CLAIMED;
        this.claimedAt = now;
    }

    /** Statut à afficher : celui enregistré, sauf pour une offre PENDING que le job d'expiration n'a pas encore vue. */
    public OfferStatus displayedStatusAt(Instant now) {
        return status == OfferStatus.PENDING ? statusAt(now) : status;
    }

    /** Échéance de l'offre atteinte, ou créneau commencé. */
    public boolean isDueAt(Instant now) {
        return !now.isBefore(expiresAt) || slot.hasStartedAt(now);
    }

    public void expire() {
        requirePending();
        this.status = OfferStatus.EXPIRED;
    }

    public void supersede() {
        requirePending();
        this.status = OfferStatus.SUPERSEDED;
    }

    private void requirePending() {
        if (status != OfferStatus.PENDING) {
            throw new IllegalStateException("Offre déjà close, statut : " + status);
        }
    }

    public Long getId() {
        return id;
    }

    public Slot getSlot() {
        return slot;
    }

    public WaitlistEntry getWaitlistEntry() {
        return waitlistEntry;
    }

    public String getToken() {
        return token;
    }

    public OfferStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public Instant getClaimedAt() {
        return claimedAt;
    }
}
