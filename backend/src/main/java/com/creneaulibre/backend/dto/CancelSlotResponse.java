package com.creneaulibre.backend.dto;

/** @param offersSent nombre d'offres créées ; les SMS et courriels partent après le commit */
public record CancelSlotResponse(SlotDto slot, int offersSent) {
}
