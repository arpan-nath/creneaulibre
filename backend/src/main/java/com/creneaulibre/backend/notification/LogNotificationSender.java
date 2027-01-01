package com.creneaulibre.backend.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Channel without a provider: nothing is sent, and only the channel is logged. Never the recipient nor the claim link,
 * whose token is a secret: this sender also runs in production with NOTIFICATION_ALLOW_LOG_FALLBACK=true. The link
 * is available to the clinic from GET /api/clinics/{clinicId}/slots/{slotId}/offers.
 */
class LogNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(LogNotificationSender.class);

    @Override
    public DeliveryResult send(OfferNotification notification) {
        log.info("Notification {} not sent: no provider is configured for this channel", notification.channel());
        // Not SENT: the patient receives nothing.
        return DeliveryResult.refused("NO_PROVIDER");
    }
}
