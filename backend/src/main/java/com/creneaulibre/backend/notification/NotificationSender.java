package com.creneaulibre.backend.notification;

import java.util.function.Consumer;

/** Envoi d'un SMS ou d'un courriel. Appelé après le commit, hors du fil de la requête HTTP. */
public interface NotificationSender {

    /** An exception, unlike a failed delivery, is unexpected. */
    DeliveryResult send(OfferNotification notification);

    /**
     * The same for a caller that holds the lock of the contact of the patient. Nothing may take it during the call, not
     * even from another connection: it would wait for the end of the call itself.
     *
     * @param afterRelease receives what may wait for the database, such as recording an opt-out, for the caller to run later
     */
    default DeliveryResult send(OfferNotification notification, Consumer<Runnable> afterRelease) {
        return send(notification);
    }

    /**
     * Whether the provider of this channel recognizes a second attempt of a same message, and then sends nothing. If not,
     * a message that may have left must never be sent again. To be overridden only with a proof in docs/decisions.md.
     */
    default boolean deduplicatesRetries(OfferNotification.Channel channel) {
        return false;
    }
}
