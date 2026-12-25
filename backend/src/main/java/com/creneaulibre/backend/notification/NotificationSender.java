package com.creneaulibre.backend.notification;

/** Envoi d'un SMS ou d'un courriel. Appelé après le commit, hors du fil de la requête HTTP. */
public interface NotificationSender {

    void send(OfferNotification notification);
}
