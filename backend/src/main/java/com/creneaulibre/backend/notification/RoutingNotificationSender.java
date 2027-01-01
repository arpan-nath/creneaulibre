package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.OfferNotification.Channel;
import java.util.function.Consumer;

/** Choisit l'expéditeur selon le canal. */
class RoutingNotificationSender implements NotificationSender {

    private final NotificationSender sms;
    private final NotificationSender email;

    RoutingNotificationSender(NotificationSender sms, NotificationSender email) {
        this.sms = sms;
        this.email = email;
    }

    @Override
    public DeliveryResult send(OfferNotification notification) {
        return senderOf(notification.channel()).send(notification);
    }

    @Override
    public DeliveryResult send(OfferNotification notification, Consumer<Runnable> afterRelease) {
        return senderOf(notification.channel()).send(notification, afterRelease);
    }

    @Override
    public boolean deduplicatesRetries(Channel channel) {
        return senderOf(channel).deduplicatesRetries(channel);
    }

    private NotificationSender senderOf(Channel channel) {
        return switch (channel) {
            case SMS -> sms;
            case EMAIL -> email;
        };
    }
}
