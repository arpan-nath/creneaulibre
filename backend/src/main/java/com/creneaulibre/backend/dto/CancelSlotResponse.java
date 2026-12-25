package com.creneaulibre.backend.dto;

/** @param offersSent nombre d'offres créées (l'envoi des SMS et courriels n'est pas encore implémenté) */
public record CancelSlotResponse(SlotDto slot, int offersSent) {
}
