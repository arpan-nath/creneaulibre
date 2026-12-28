package com.creneaulibre.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "clinics")
public class Clinic {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(nullable = false, unique = true, length = 100)
    private String slug;

    @Column(nullable = false, length = 64)
    private String timezone = "America/Toronto";

    @Column(nullable = false)
    private String contactEmail;

    /** Shown to the patients, like the phone; null when the clinic has not provided it. */
    @Column(length = 255)
    private String address;

    @Column(length = 40)
    private String phone;

    @Column(unique = true, length = 128)
    private String stripeCustomerId;

    @Column(unique = true, length = 128)
    private String stripeSubscriptionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SubscriptionPlan subscriptionPlan = SubscriptionPlan.TRIAL;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SubscriptionStatus subscriptionStatus = SubscriptionStatus.TRIALING;

    private Instant trialEndsAt;

    private Instant currentPeriodEnd;

    /** Date of the last Stripe event applied, in epoch seconds; null before the first one. */
    private Long lastStripeEventCreatedAt;

    /** Secret of the public .ics feed; null for clinics created before v1.5, until it is first needed. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(unique = true, length = 64)
    private String calendarFeedToken;

    /** Public demo, opened by an anonymous visitor: must never trigger an external send nor a payment. */
    @Column(name = "is_demo", nullable = false)
    private boolean demo;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected Clinic() {
    }

    public Clinic(String name, String slug, String contactEmail) {
        this.name = name;
        this.slug = slug;
        this.contactEmail = contactEmail;
    }

    /** Replaces both values; null removes one. */
    public void updateContact(String address, String phone) {
        this.address = address;
        this.phone = phone;
    }

    public void startTrial(Instant endsAt) {
        this.subscriptionPlan = SubscriptionPlan.TRIAL;
        this.subscriptionStatus = SubscriptionStatus.TRIALING;
        this.trialEndsAt = endsAt;
    }

    /** Paid subscription, or trial still running. A trial without an end date is considered over. */
    public boolean isSubscribedAt(Instant now) {
        return switch (subscriptionStatus) {
            case ACTIVE -> true;
            case TRIALING -> trialEndsAt != null && now.isBefore(trialEndsAt);
            case PAST_DUE, CANCELED -> false;
        };
    }

    /** @param customerId null to keep the current customer */
    public void linkStripe(String customerId, String subscriptionId) {
        if (customerId != null) {
            this.stripeCustomerId = customerId;
        }
        this.stripeSubscriptionId = subscriptionId;
    }

    /** @param created date of the event in epoch seconds, or null if unknown */
    public boolean isOlderThanLastStripeEvent(Long created) {
        return created != null && lastStripeEventCreatedAt != null && created < lastStripeEventCreatedAt;
    }

    /** Never moves the date backwards. A null date is not recorded. */
    public void recordStripeEvent(Long created) {
        if (created != null && !isOlderThanLastStripeEvent(created)) {
            this.lastStripeEventCreatedAt = created;
        }
    }

    /** Whether Stripe still bills a subscription, even if the last payment failed. */
    public boolean hasRunningSubscription() {
        return subscriptionStatus == SubscriptionStatus.ACTIVE || subscriptionStatus == SubscriptionStatus.PAST_DUE;
    }

    public boolean hasStripeCustomer() {
        return stripeCustomerId != null && !stripeCustomerId.isBlank();
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getSlug() {
        return slug;
    }

    public String getTimezone() {
        return timezone;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public String getAddress() {
        return address;
    }

    public String getPhone() {
        return phone;
    }

    public String getStripeCustomerId() {
        return stripeCustomerId;
    }

    public String getStripeSubscriptionId() {
        return stripeSubscriptionId;
    }

    public SubscriptionPlan getSubscriptionPlan() {
        return subscriptionPlan;
    }

    public void setSubscriptionPlan(SubscriptionPlan subscriptionPlan) {
        this.subscriptionPlan = subscriptionPlan;
    }

    public SubscriptionStatus getSubscriptionStatus() {
        return subscriptionStatus;
    }

    public void setSubscriptionStatus(SubscriptionStatus subscriptionStatus) {
        this.subscriptionStatus = subscriptionStatus;
    }

    public Instant getTrialEndsAt() {
        return trialEndsAt;
    }

    public Instant getCurrentPeriodEnd() {
        return currentPeriodEnd;
    }

    public void setCurrentPeriodEnd(Instant currentPeriodEnd) {
        this.currentPeriodEnd = currentPeriodEnd;
    }

    public String getCalendarFeedToken() {
        return calendarFeedToken;
    }

    public void setCalendarFeedToken(String calendarFeedToken) {
        this.calendarFeedToken = calendarFeedToken;
    }

    public boolean isDemo() {
        return demo;
    }

    public void setDemo(boolean demo) {
        this.demo = demo;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
