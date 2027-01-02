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

    /** First consent, whatever the channel (CASL, Law 25); null if none was ever recorded. */
    private Instant consentGivenAt;

    private Instant smsConsentAt;

    private Instant emailConsentAt;

    /** Name of the {@link ConsentSource} of the last consent recorded, except that PATIENT_FORM is never replaced. */
    @Column(length = 32)
    private String consentSource;

    /** Wording of that consent, see {@link ConsentTexts#CURRENT_VERSION}. */
    @Column(length = 32)
    private String consentTextVersion;

    /** User of the clinic who attested that consent; null for the public form, and once the user is deleted. */
    private Long consentRecordedByUserId;

    /** Date of the first STOP since the last START. The consent is kept, but no longer has any effect. */
    private Instant smsOptedOutAt;

    /**
     * When the last SMS opt-out was received, to the microsecond, and its id in the inbox: the order of the inbox, whose row
     * is deleted. Null if unknown (previous version of the application). Only to be read if smsOptedOutAt is not null.
     */
    private Instant smsLastOptOutAt;

    private Long smsLastOptOutId;

    /** The SMS opt-out is not attributed to this clinic, which only sees UNAVAILABLE. Never returned. */
    @Column(nullable = false)
    private boolean smsOptOutHidden;

    private Instant emailUnsubscribedAt;

    /** Secret of the unsubscribe link. */
    @Column(nullable = false, updatable = false, length = 64)
    private String unsubscribeToken;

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
            Instant createdAt,
            String unsubscribeToken) {
        this.clinic = clinic;
        this.service = service;
        this.patientName = patientName;
        this.patientEmail = patientEmail;
        this.patientPhone = patientPhone;
        this.notifyChannel = notifyChannel;
        this.createdAt = createdAt.truncatedTo(ChronoUnit.SECONDS);
        this.unsubscribeToken = unsubscribeToken;
    }

    /**
     * Has no effect on an opt-out, which always prevails.
     *
     * @param recordedByUserId null for the public form
     * @param givenAt truncated to the second, like the column
     */
    public void recordConsent(ContactChannel channel, ConsentSource source, String textVersion, Long recordedByUserId,
            Instant givenAt) {
        Instant at = givenAt.truncatedTo(ChronoUnit.SECONDS);
        switch (channel) {
            case SMS -> smsConsentAt = at;
            case EMAIL -> emailConsentAt = at;
        }
        if (consentGivenAt == null) {
            consentGivenAt = at;
        }
        this.consentSource = source.name();
        this.consentTextVersion = textVersion;
        this.consentRecordedByUserId = recordedByUserId;
    }

    /**
     * Records the consent attested by the clinic. The consent that the patient gave in the public form is a better
     * proof: its dates, its source and its wording are kept, and only a channel without any consent gets a date. The
     * author of the attestation is then only in the audit log.
     */
    public void attestConsent(ContactChannel channel, String textVersion, Long recordedByUserId, Instant givenAt) {
        if (!ConsentSource.PATIENT_FORM.name().equals(consentSource)) {
            recordConsent(channel, ConsentSource.CLINIC_ATTESTED, textVersion, recordedByUserId, givenAt);
            return;
        }
        Instant at = givenAt.truncatedTo(ChronoUnit.SECONDS);
        switch (channel) {
            case SMS -> smsConsentAt = smsConsentAt == null ? at : smsConsentAt;
            case EMAIL -> emailConsentAt = emailConsentAt == null ? at : emailConsentAt;
        }
    }

    /**
     * Keeps the date of an earlier opt-out. The row must be locked, unless it is new.
     *
     * @return whether anything changed
     */
    public boolean optOut(ContactChannel channel, Instant now) {
        Instant at = now.truncatedTo(ChronoUnit.SECONDS);
        if ((channel == ContactChannel.SMS ? smsOptedOutAt : emailUnsubscribedAt) != null) {
            return false;
        }
        switch (channel) {
            case SMS -> smsOptedOutAt = at;
            case EMAIL -> emailUnsubscribedAt = at;
        }
        return true;
    }

    /**
     * Records an SMS opt-out. Only the clinic to which it is attributed sees OPTED_OUT; the others see UNAVAILABLE.
     *
     * @return whether the entry changed for its clinic, which is when that clinic gets an audit event
     */
    public boolean optOutSms(Instant now, boolean hidden) {
        if (!optOut(ContactChannel.SMS, now)) {
            return false;
        }
        this.smsOptOutHidden = hidden;
        return !hidden;
    }

    /**
     * The same for a request of the inbox, which also becomes the last one, unless a later one is known. The date and the
     * clinic of an earlier opt-out are kept. The row must be locked.
     */
    public boolean optOutSms(Instant receivedAt, long requestId, boolean hidden) {
        boolean first = smsOptedOutAt == null;
        boolean changed = optOutSms(receivedAt, hidden);
        if (first || smsLastOptOutAt == null || isAfterLastSmsOptOut(receivedAt, requestId)) {
            this.smsLastOptOutAt = receivedAt;
            this.smsLastOptOutId = requestId;
        }
        return changed;
    }

    /** For a new entry, the opt-out of another one of the same phone number, with its dates. */
    public void inheritSmsOptOut(Instant optedOutAt, Instant lastAt, Long lastId, boolean hidden) {
        optOutSms(optedOutAt, hidden);
        this.smsLastOptOutAt = lastAt;
        this.smsLastOptOutId = lastId;
    }

    /**
     * Whether a START received then can cancel the SMS opt-out: only if it came after the last one.
     *
     * <p>If only the second of the opt-out is known, the START must come in a later one. Within the same second, nobody
     * knows which came last, and the opt-out stays: at worst the patient has to reply START again.
     */
    public boolean isSmsOptOutBefore(Instant receivedAt, long requestId) {
        if (smsOptedOutAt == null) {
            return true;
        }
        // smsOptedOutAt is later if the previous version of the application opted the entry out again.
        if (smsLastOptOutAt == null || smsOptedOutAt.isAfter(smsLastOptOutAt)) {
            return receivedAt.truncatedTo(ChronoUnit.SECONDS).isAfter(smsOptedOutAt);
        }
        // Strictly later: at the same microsecond, the id does not tell which came last, since an INSERT that is tried
        // again gets a higher one. The opt-out stays.
        int order = receivedAt.compareTo(smsLastOptOutAt);
        return order > 0;
    }

    private boolean isAfterLastSmsOptOut(Instant receivedAt, long requestId) {
        int order = receivedAt.compareTo(smsLastOptOutAt);
        return order > 0 || order == 0 && smsLastOptOutId != null && requestId > smsLastOptOutId;
    }

    public boolean isSmsOptOutHidden() {
        return smsOptOutHidden;
    }

    /**
     * Only at the request of the patient (START). The row must be locked.
     *
     * @return whether anything changed
     */
    public boolean clearSmsOptOut() {
        boolean optedOut = smsOptedOutAt != null;
        this.smsOptedOutAt = null;
        this.smsLastOptOutAt = null;
        this.smsLastOptOutId = null;
        this.smsOptOutHidden = false;
        return optedOut;
    }

    /** Email or phone number as stored; may be null or blank. */
    public String contact(ContactChannel channel) {
        return switch (channel) {
            case SMS -> patientPhone;
            case EMAIL -> patientEmail;
        };
    }

    public ChannelConsentStatus consentStatus(ContactChannel channel) {
        String contact = contact(channel);
        if (contact == null || contact.isBlank()) {
            return ChannelConsentStatus.NOT_PROVIDED;
        }
        boolean sms = channel == ContactChannel.SMS;
        if (sms && smsOptedOutAt != null && smsOptOutHidden) {
            return ChannelConsentStatus.UNAVAILABLE;
        }
        if ((sms ? smsOptedOutAt : emailUnsubscribedAt) != null) {
            return ChannelConsentStatus.OPTED_OUT;
        }
        return (sms ? smsConsentAt : emailConsentAt) != null
                ? ChannelConsentStatus.OK : ChannelConsentStatus.NO_CONSENT;
    }

    /** Whether the patient chose this channel and can be notified on it. An invalid contact would never be used. */
    public boolean isNotifiableBy(ContactChannel channel) {
        return (notifyChannel == NotifyChannel.BOTH || notifyChannel.name().equals(channel.name()))
                && consentStatus(channel) == ChannelConsentStatus.OK
                && ContactNormalizer.normalize(channel, contact(channel)) != null;
    }

    /** Chosen channels on which the patient can really be notified; null if there is none. */
    public NotifyChannel notifiableChannel() {
        return notifiableChannel(consentStatus(ContactChannel.SMS));
    }

    /** @param smsStatus computed over all the entries of the phone number */
    public NotifyChannel notifiableChannel(ChannelConsentStatus smsStatus) {
        boolean email = isNotifiableBy(ContactChannel.EMAIL);
        boolean sms = isNotifiableBy(ContactChannel.SMS) && smsStatus == ChannelConsentStatus.OK;
        if (email && sms) {
            return NotifyChannel.BOTH;
        }
        return email ? NotifyChannel.EMAIL : sms ? NotifyChannel.SMS : null;
    }

    public void markNotified() {
        this.status = WaitlistStatus.NOTIFIED;
    }

    /**
     * Erases the contact details of a removed entry (issue #27). The phone stays only while the entry carries an SMS
     * opt-out, and the email only while it carries an unsubscribe: they are the keys by which the opt-out is found for
     * the other entries of the same contact. The unsubscribe token is replaced apart, because it is not updatable.
     */
    public void eraseContactDetails() {
        this.patientName = "";
        if (smsOptedOutAt == null) {
            this.patientPhone = null;
        }
        if (emailUnsubscribedAt == null) {
            this.patientEmail = null;
        }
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

    public Instant getSmsOptedOutAt() {
        return smsOptedOutAt;
    }

    public Instant getEmailUnsubscribedAt() {
        return emailUnsubscribedAt;
    }

    public String getUnsubscribeToken() {
        return unsubscribeToken;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
