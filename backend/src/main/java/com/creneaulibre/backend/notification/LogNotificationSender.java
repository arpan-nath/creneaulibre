package com.creneaulibre.backend.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Développement et tests : n'envoie rien, mais journalise le lien pour pouvoir l'ouvrir. */
class LogNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(LogNotificationSender.class);

    @Override
    public void send(OfferNotification notification) {
        log.info("Notification {} à {} : {}",
                notification.channel(), notification.recipient(), notification.claimUrl());
    }
}
