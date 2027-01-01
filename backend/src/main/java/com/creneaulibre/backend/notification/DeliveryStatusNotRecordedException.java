package com.creneaulibre.backend.notification;

/**
 * A provider delivery status callback could not be stored because the database was busy or unavailable.
 * Mapped to HTTP 503 SERVICE_BUSY so Twilio retries the callback.
 */
public class DeliveryStatusNotRecordedException extends RuntimeException {

    public DeliveryStatusNotRecordedException(Throwable cause) {
        super("Delivery status could not be recorded", cause);
    }
}
