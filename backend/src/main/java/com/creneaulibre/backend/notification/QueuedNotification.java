package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.OfferNotification.Channel;

/** Reference to a row of notification_outbox. */
public record QueuedNotification(long outboxId, Channel channel) {
}
