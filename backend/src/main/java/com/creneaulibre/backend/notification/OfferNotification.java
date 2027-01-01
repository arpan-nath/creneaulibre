package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.WaitlistEntry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Message à envoyer à un patient sur un canal ; c'est aussi le corps JSON envoyé au webhook.
 *
 * @param recipient courriel ou numéro de téléphone, selon le canal
 * @param waitlistEntryId whose consent is checked again right before sending
 * @param unsubscribeUrl page for the patient; null for an SMS, which is stopped by a reply
 * @param oneClickUnsubscribeUrl for mail software (RFC 8058); null for an SMS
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
        String oneClickUnsubscribeUrl) {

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

    /** One message per chosen channel on which the patient can be notified; to be called in the transaction. */
    public static List<OfferNotification> forOffer(
            SlotOffer offer, String claimUrl, String unsubscribeUrl, String oneClickUnsubscribeUrl) {
        WaitlistEntry entry = offer.getWaitlistEntry();
        List<OfferNotification> notifications = new ArrayList<>();
        if (entry.isNotifiableBy(ContactChannel.EMAIL)) {
            notifications.add(of(Channel.EMAIL, offer, claimUrl, unsubscribeUrl, oneClickUnsubscribeUrl));
        }
        if (entry.isNotifiableBy(ContactChannel.SMS)) {
            notifications.add(of(Channel.SMS, offer, claimUrl, null, null));
        }
        return notifications;
    }

    private static OfferNotification of(Channel channel, SlotOffer offer, String claimUrl, String unsubscribeUrl,
            String oneClickUnsubscribeUrl) {
        WaitlistEntry entry = offer.getWaitlistEntry();
        return new OfferNotification(channel, entry.contact(channel.contact()), claimUrl, entry.getPatientName(),
                offer.getSlot().getClinic().getName(), offer.getSlot().getService().getName(),
                offer.getSlot().getStartsAt(), offer.getExpiresAt(), entry.getId(), unsubscribeUrl,
                oneClickUnsubscribeUrl);
    }
}
