package com.creneaulibre.backend.notification;

import java.util.List;

/**
 * Publié dans la transaction qui crée les offres, traité après elle. Holds no patient data, only the rows of the outbox
 * to send.
 */
public record OffersCreatedEvent(List<QueuedNotification> notifications) {
}
