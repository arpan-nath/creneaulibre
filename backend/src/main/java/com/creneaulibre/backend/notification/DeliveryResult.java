package com.creneaulibre.backend.notification;

/**
 * What became of one attempt to send a message.
 *
 * @param errorCode stable code, stored and logged: never a value received from a provider as is, which could quote the
 *     patient; null once sent
 * @param retryAfter Retry-After header of the provider, as received; null without any. Never logged
 * @param providerMessageId sanitized provider message identifier (e.g. Twilio SID) when accepted; null otherwise
 */
public record DeliveryResult(Outcome outcome, String errorCode, String retryAfter, String providerMessageId) {

    public DeliveryResult(Outcome outcome, String errorCode, String retryAfter) {
        this(outcome, errorCode, retryAfter, null);
    }

    public enum Outcome {
        /** Accepted by the provider. */
        SENT,
        /** Not delivered, for a reason that can go away: worth another attempt. */
        RETRYABLE,
        /** Refused for good: another attempt would fail as well. */
        PERMANENT,
        /** Possibly delivered, and the provider could not recognize a second attempt: never retried. */
        AMBIGUOUS,
        /** Deliberately not sent, for example without consent: not a failure. */
        REFUSED
    }

    public static DeliveryResult sent() {
        return sent(null);
    }

    public static DeliveryResult sent(String providerMessageId) {
        return new DeliveryResult(Outcome.SENT, null, null, providerMessageId);
    }

    public static DeliveryResult retryable(String errorCode) {
        return retryable(errorCode, null);
    }

    public static DeliveryResult retryable(String errorCode, String retryAfter) {
        return new DeliveryResult(Outcome.RETRYABLE, errorCode, retryAfter, null);
    }

    public static DeliveryResult permanent(String errorCode) {
        return new DeliveryResult(Outcome.PERMANENT, errorCode, null, null);
    }

    public static DeliveryResult ambiguous(String errorCode) {
        return new DeliveryResult(Outcome.AMBIGUOUS, errorCode, null, null);
    }

    public static DeliveryResult refused(String errorCode) {
        return new DeliveryResult(Outcome.REFUSED, errorCode, null, null);
    }
}
