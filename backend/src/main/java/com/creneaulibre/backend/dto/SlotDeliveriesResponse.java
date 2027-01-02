package com.creneaulibre.backend.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/**
 * Clinic-scoped delivery status view for a single slot ({@code GET /api/slots/{slotId}/deliveries}).
 */
public record SlotDeliveriesResponse(Summary summary, List<Item> items) {

    public record Summary(int pending, int sent, int delivered, int failed) {
    }

    public record Recipient(String displayName, String maskedContact) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(
            long id,
            String channel,
            Recipient recipient,
            String status,
            Instant updatedAt,
            String errorCode) {
    }
}
