package com.creneaulibre.backend.notification;

/** Envoi d'un SMS ou d'un courriel. Appelé après le commit, hors du fil de la requête HTTP. */
public interface NotificationSender {

    /** An exception, unlike a failed delivery, is unexpected. */
    DeliveryResult send(OfferNotification notification);

    /**
     * Whether the provider of this channel recognizes a second attempt of a same message, and then sends nothing. If not,
     * a message that may have left must never be sent again. To be overridden only with a proof in docs/decisions.md.
     */
    default boolean deduplicatesRetries(OfferNotification.Channel channel) {
        return false;
    }
}
