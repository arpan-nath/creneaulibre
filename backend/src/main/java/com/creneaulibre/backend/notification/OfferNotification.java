package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.service.PublicLinks;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Message à envoyer à un patient sur un canal ; c'est aussi le corps JSON envoyé au webhook.
 *
 * @param recipient courriel ou numéro de téléphone, selon le canal
 * @param waitlistEntryId whose consent is checked again right before sending
 * @param unsubscribeUrl page for the patient; null for an SMS, which is stopped by a reply
 * @param oneClickUnsubscribeUrl for mail software (RFC 8058); null for an SMS
 * @param idempotencyKey the same for all the attempts of this message, and only for them; null outside the outbox. Sent
 *     as a header, not in the body
 */
public record OfferNotification(
        Channel channel,
        String recipient,
        String claimUrl,
        String patientName,
        String clinicName,
        String serviceName,
        Instant startsAt,
        Instant expiresAt,
        Long waitlistEntryId,
        String unsubscribeUrl,
        String oneClickUnsubscribeUrl,
        @JsonIgnore String idempotencyKey) {

    public enum Channel {
        EMAIL(ContactChannel.EMAIL), SMS(ContactChannel.SMS);

        private final ContactChannel contact;

        Channel(ContactChannel contact) {
            this.contact = contact;
        }

        ContactChannel contact() {
            return contact;
        }
    }

    /** No email can be built without a way to unsubscribe. */
    public OfferNotification {
        if (channel == Channel.EMAIL) {
            Objects.requireNonNull(unsubscribeUrl, "unsubscribeUrl");
            Objects.requireNonNull(oneClickUnsubscribeUrl, "oneClickUnsubscribeUrl");
        }
    }

    /** Not tied to a row of the outbox: a second attempt could not be recognized as such. */
    public OfferNotification(Channel channel, String recipient, String claimUrl, String patientName, String clinicName,
            String serviceName, Instant startsAt, Instant expiresAt, Long waitlistEntryId, String unsubscribeUrl,
            String oneClickUnsubscribeUrl) {
        this(channel, recipient, claimUrl, patientName, clinicName, serviceName, startsAt, expiresAt, waitlistEntryId,
                unsubscribeUrl, oneClickUnsubscribeUrl, null);
    }

    /** The chosen channels on which the patient can be notified; to be called in the transaction. */
    public static List<Channel> channelsFor(WaitlistEntry entry) {
        return Stream.of(Channel.EMAIL, Channel.SMS).filter(channel -> entry.isNotifiableBy(channel.contact())).toList();
    }

    /** Built again from the database for each attempt; to be called in the transaction. */
    static OfferNotification of(Channel channel, SlotOffer offer, PublicLinks links, String idempotencyKey) {
        WaitlistEntry entry = offer.getWaitlistEntry();
        boolean email = channel == Channel.EMAIL;
        return new OfferNotification(channel, entry.contact(channel.contact()), links.claimUrl(offer.getToken()),
                entry.getPatientName(), offer.getSlot().getClinic().getName(), offer.getSlot().getService().getName(),
                offer.getSlot().getStartsAt(), offer.getExpiresAt(), entry.getId(),
                email ? links.unsubscribeUrl(entry.getUnsubscribeToken()) : null,
                email ? links.oneClickUnsubscribeUrl(entry.getUnsubscribeToken()) : null, idempotencyKey);
    }
}
