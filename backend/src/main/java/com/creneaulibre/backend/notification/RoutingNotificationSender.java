package com.creneaulibre.backend.notification;

/** Choisit l'expéditeur selon le canal. */
class RoutingNotificationSender implements NotificationSender {

    private final NotificationSender sms;
    private final NotificationSender email;

    RoutingNotificationSender(NotificationSender sms, NotificationSender email) {
        this.sms = sms;
        this.email = email;
    }

    @Override
    public void send(OfferNotification notification) {
        NotificationSender sender = switch (notification.channel()) {
            case SMS -> sms;
            case EMAIL -> email;
        };
        sender.send(notification);
    }
}
