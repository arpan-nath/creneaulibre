package com.creneaulibre.backend.notification;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Réglages des envois. Une valeur absente et une valeur vide sont équivalentes : "". */
@ConfigurationProperties("app.notifications")
record NotificationProperties(
        String webhookUrl,
        @DefaultValue("2s") Duration connectTimeout,
        @DefaultValue("5s") Duration readTimeout,
        @DefaultValue Twilio twilio,
        @DefaultValue Resend resend,
        @DefaultValue("false") boolean allowLogFallback) {

    NotificationProperties {
        webhookUrl = clean(webhookUrl);
    }

    /** L'URL du webhook est souvent secrète. */
    @Override
    public String toString() {
        return "NotificationProperties[connectTimeout=" + connectTimeout + ", readTimeout=" + readTimeout + "]";
    }

    /** @param webhookUrl public URL of the webhook of this API, when it cannot be deduced from the request */
    record Twilio(String accountSid, String authToken, String fromNumber, String baseUrl, String webhookUrl) {

        Twilio {
            accountSid = clean(accountSid);
            authToken = clean(authToken);
            fromNumber = clean(fromNumber);
            baseUrl = cleanOr(baseUrl, "https://api.twilio.com");
            webhookUrl = clean(webhookUrl);
        }

        boolean isAbsent() {
            return accountSid.isEmpty() && authToken.isEmpty() && fromNumber.isEmpty();
        }

        List<String> missingVariables() {
            List<String> missing = new ArrayList<>();
            addIfEmpty(missing, accountSid, "TWILIO_ACCOUNT_SID");
            addIfEmpty(missing, authToken, "TWILIO_AUTH_TOKEN");
            addIfEmpty(missing, fromNumber, "TWILIO_FROM_NUMBER");
            return missing;
        }

        /** Ne pas journaliser les identifiants. */
        @Override
        public String toString() {
            return "Twilio[]";
        }
    }

    record Resend(String apiKey, String fromEmail, String baseUrl) {

        Resend {
            apiKey = clean(apiKey);
            fromEmail = clean(fromEmail);
            baseUrl = cleanOr(baseUrl, "https://api.resend.com");
        }

        boolean isAbsent() {
            return apiKey.isEmpty() && fromEmail.isEmpty();
        }

        List<String> missingVariables() {
            List<String> missing = new ArrayList<>();
            addIfEmpty(missing, apiKey, "RESEND_API_KEY");
            addIfEmpty(missing, fromEmail, "RESEND_FROM_EMAIL");
            return missing;
        }

        /** Ne pas journaliser la clé. */
        @Override
        public String toString() {
            return "Resend[]";
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    private static String cleanOr(String value, String defaultValue) {
        String cleaned = clean(value);
        return cleaned.isEmpty() ? defaultValue : cleaned;
    }

    private static void addIfEmpty(List<String> missing, String value, String variable) {
        if (value.isEmpty()) {
            missing.add(variable);
        }
    }
}
