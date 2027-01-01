package com.creneaulibre.backend.notification;

/** Envoi d'un SMS ou d'un courriel. Appelé après le commit, hors du fil de la requête HTTP. */
public interface NotificationSender {

    /** An exception, unlike a failed delivery, is unexpected. */
    DeliveryResult send(OfferNotification notification);
}
