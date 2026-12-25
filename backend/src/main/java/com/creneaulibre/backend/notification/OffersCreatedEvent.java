package com.creneaulibre.backend.notification;

import java.util.List;

/** Publié dans la transaction qui crée les offres ; ne contient aucune entité, car il est traité après elle. */
public record OffersCreatedEvent(List<OfferNotification> notifications) {
}
