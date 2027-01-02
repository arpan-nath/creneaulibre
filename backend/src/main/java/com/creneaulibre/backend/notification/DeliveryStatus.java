package com.creneaulibre.backend.notification;

import java.util.Locale;
import java.util.Optional;

/**
 * Provider-side delivery status of an outbox message, progressing monotonically:
 * {@code ACCEPTED -> SENT -> (DELIVERED | UNDELIVERED | FAILED)}.
 */
public enum DeliveryStatus {
    ACCEPTED(1),
    SENT(2),
    DELIVERED(3),
    UNDELIVERED(3),
    FAILED(3);

    private final int rank;

    DeliveryStatus(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }

    public boolean isFailure() {
        return this == UNDELIVERED || this == FAILED;
    }

    /** Maps a Twilio MessageStatus / SmsStatus callback value; unknown or blank values are ignored. */
    public static Optional<DeliveryStatus> fromTwilio(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        return switch (raw.strip().toLowerCase(Locale.ROOT)) {
            case "queued", "accepted", "sending", "scheduled" -> Optional.of(ACCEPTED);
            case "sent" -> Optional.of(SENT);
            case "delivered", "read" -> Optional.of(DELIVERED);
            case "undelivered" -> Optional.of(UNDELIVERED);
            case "failed", "canceled" -> Optional.of(FAILED);
            default -> Optional.empty();
        };
    }
}
