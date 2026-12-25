package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.WaitlistEntry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Message à envoyer à un patient sur un canal ; c'est aussi le corps JSON envoyé au webhook.
 *
 * @param recipient courriel ou numéro de téléphone, selon le canal
 */
public record OfferNotification(
        Channel channel,
        String recipient,
        String claimUrl,
        String patientName,
        String clinicName,
        String serviceName,
        Instant startsAt,
        Instant expiresAt) {

    public enum Channel {
        EMAIL, SMS
    }

    /** Un message par canal choisi dont la coordonnée est connue ; à appeler dans la transaction. */
    public static List<OfferNotification> forOffer(SlotOffer offer, String claimUrl) {
        WaitlistEntry entry = offer.getWaitlistEntry();
        NotifyChannel chosen = entry.getNotifyChannel();
        List<OfferNotification> notifications = new ArrayList<>();
        if (chosen != NotifyChannel.SMS && hasText(entry.getPatientEmail())) {
            notifications.add(of(Channel.EMAIL, entry.getPatientEmail(), offer, claimUrl));
        }
        if (chosen != NotifyChannel.EMAIL && hasText(entry.getPatientPhone())) {
            notifications.add(of(Channel.SMS, entry.getPatientPhone(), offer, claimUrl));
        }
        return notifications;
    }

    private static OfferNotification of(Channel channel, String recipient, SlotOffer offer, String claimUrl) {
        return new OfferNotification(channel, recipient, claimUrl, offer.getWaitlistEntry().getPatientName(),
                offer.getSlot().getClinic().getName(), offer.getSlot().getService().getName(),
                offer.getSlot().getStartsAt(), offer.getExpiresAt());
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
