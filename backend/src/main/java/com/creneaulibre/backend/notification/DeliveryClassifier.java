package com.creneaulibre.backend.notification;

import java.util.Locale;
import java.util.Set;

/**
 * Decides whether a failed delivery is worth another attempt, from the documentation of each provider (URLs and reasons
 * in docs/decisions.md).
 */
final class DeliveryClassifier {

    /** Too many requests at once: https://www.twilio.com/docs/api/errors/20429 */
    private static final int TWILIO_TOO_MANY_REQUESTS = 20429;

    /** 429 as well, but they do not go away before the end of an offer. */
    private static final Set<String> RESEND_QUOTAS = Set.of("daily_quota_exceeded", "monthly_quota_exceeded");

    /** 409 because of another request in progress. The other ones, such as a key reused for another email, are final. */
    private static final Set<String> RESEND_CONCURRENT = Set.of("concurrent_idempotent_requests", "resource_locked");

    /**
     * https://resend.com/docs/api-reference/errors, for what sending an email can cause. Any other name is ignored: what
     * is stored and logged must not come from the body of an answer, which can quote the patient.
     */
    private static final Set<String> RESEND_ERRORS = Set.of(
            "invalid_idempotency_key", "validation_error", "missing_api_key", "restricted_api_key", "suspended_api_key",
            "invalid_permission", "email_above_quota", "not_found", "method_not_allowed",
            "concurrent_idempotent_requests", "invalid_idempotent_request", "resource_locked", "invalid_attachment",
            "invalid_parameter", "missing_required_field", "missing_required_parameter", "daily_quota_exceeded",
            "monthly_quota_exceeded", "rate_limit_exceeded", "application_error", "service_unavailable",
            "dns_lookup_failed");

    private DeliveryClassifier() {
    }

    /** Twilio has no idempotency key: once it may have received the SMS, without any answer, it is not sent again. */
    static DeliveryResult twilio(HttpReply reply) {
        // The codes of Twilio have five digits; anything else could be a part of a phone number.
        boolean known = reply.code() >= 10_000 && reply.code() <= 99_999;
        return classify("TWILIO", reply, known ? String.valueOf(reply.code()) : null,
                isTransient(reply.status()) || reply.code() == TWILIO_TOO_MANY_REQUESTS,
                DeliveryResult.ambiguous("TWILIO_READ_TIMEOUT_AMBIGUOUS"));
    }

    /** Resend recognizes a second attempt by its Idempotency-Key, for 24 hours. */
    static DeliveryResult resend(HttpReply reply) {
        String name = RESEND_ERRORS.contains(reply.name()) ? reply.name() : null;
        boolean isTransient = name != null && RESEND_CONCURRENT.contains(name)
                || isTransient(reply.status()) && (name == null || !RESEND_QUOTAS.contains(name));
        return classify("RESEND", reply, name == null ? null : name.toUpperCase(Locale.ROOT), isTransient,
                DeliveryResult.retryable("RESEND_READ_TIMEOUT"));
    }

    /** The key is sent, but nothing guarantees that the service behind the webhook uses it. */
    static DeliveryResult webhook(HttpReply reply) {
        return classify("WEBHOOK", reply, null, isTransient(reply.status()),
                DeliveryResult.ambiguous("WEBHOOK_READ_TIMEOUT_AMBIGUOUS"));
    }

    /** @param error code given by the provider, safe to store; null without any */
    private static DeliveryResult classify(String provider, HttpReply reply, String error, boolean isTransient,
            DeliveryResult withoutAnswer) {
        return switch (reply.state()) {
            case NOT_CONNECTED -> DeliveryResult.retryable(provider + "_CONNECTION_FAILED");
            case NO_ANSWER -> withoutAnswer;
            case ANSWERED -> {
                if (reply.status() >= 200 && reply.status() < 300) {
                    yield DeliveryResult.sent();
                }
                String code = provider + "_" + (error == null ? "HTTP_" + reply.status() : error);
                yield isTransient
                        ? DeliveryResult.retryable(code, reply.retryAfter()) : DeliveryResult.permanent(code);
            }
        };
    }

    private static boolean isTransient(int status) {
        return status == 408 || status == 429 || status >= 500;
    }
}
