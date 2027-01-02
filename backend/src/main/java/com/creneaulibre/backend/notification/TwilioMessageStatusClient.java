package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.NotificationProperties.Twilio;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Reads the status of one message from Twilio ({@code GET /2010-04-01/Accounts/{AccountSid}/Messages/{Sid}.json}), for
 * the reconciliation. Never logs the answer, which contains the phone numbers and the text of the message.
 */
class TwilioMessageStatusClient {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern SAFE_SID = Pattern.compile("^[A-Za-z0-9]{1,64}$");
    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final DateTimeFormatter RFC_2822 = DateTimeFormatter.RFC_1123_DATE_TIME;

    enum Outcome {
        OK, UNAUTHORIZED, NOT_FOUND, RATE_LIMITED, SERVER_ERROR, TIMEOUT, OTHER
    }

    /**
     * @param errorCode Twilio error code, digits only; null without any
     * @param dateUpdated {@code date_updated} of the message, or null if Twilio did not give a readable one
     */
    record MessageStatus(String status, String errorCode, Instant dateUpdated) {
    }

    record Fetch(Outcome outcome, MessageStatus message) {
        static Fetch of(Outcome outcome) {
            return new Fetch(outcome, null);
        }
    }

    private final RestClient client;
    private final URI baseUrl;
    private final String accountSid;
    private final String credentials;

    TwilioMessageStatusClient(RestClient client, URI baseUrl, Twilio twilio) {
        this.client = client;
        this.baseUrl = baseUrl;
        this.accountSid = twilio.accountSid();
        this.credentials = HttpHeaders.encodeBasicAuth(twilio.accountSid(), twilio.authToken(), StandardCharsets.UTF_8);
    }

    /**
     * The whole GET, connection and body included, ends within the time left in the pass. The request is interrupted
     * when that time is over.
     */
    Fetch fetch(String sid, java.time.Duration remaining) {
        if (remaining.isZero() || remaining.isNegative()) {
            return Fetch.of(Outcome.TIMEOUT);
        }
        var task = new java.util.concurrent.FutureTask<Fetch>(() -> fetch(sid));
        Thread.ofVirtual().name("delivery-status-get").start(task);
        try {
            return task.get(remaining.toNanos(), java.util.concurrent.TimeUnit.NANOSECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            task.cancel(true);
            return Fetch.of(Outcome.TIMEOUT);
        } catch (InterruptedException e) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            return Fetch.of(Outcome.TIMEOUT);
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Error error) {
                throw error;
            }
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            return Fetch.of(Outcome.OTHER);
        }
    }

    Fetch fetch(String sid) {
        if (sid == null || !SAFE_SID.matcher(sid).matches()) {
            return Fetch.of(Outcome.OTHER);
        }
        URI url = UriComponentsBuilder.fromUri(baseUrl)
                .pathSegment("2010-04-01", "Accounts", accountSid, "Messages", sid + ".json")
                .build().encode().toUri();
        try {
            return client.get().uri(url)
                    .headers(headers -> headers.setBasicAuth(credentials))
                    .exchange((request, response) -> {
                        int code = response.getStatusCode().value();
                        if (code == 401 || code == 403) {
                            return Fetch.of(Outcome.UNAUTHORIZED);
                        }
                        if (code == 404) {
                            return Fetch.of(Outcome.NOT_FOUND);
                        }
                        if (code == 429) {
                            return Fetch.of(Outcome.RATE_LIMITED);
                        }
                        if (code >= 500) {
                            return Fetch.of(Outcome.SERVER_ERROR);
                        }
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            return Fetch.of(Outcome.OTHER);
                        }
                        JsonNode body;
                        try {
                            body = JSON.readTree(response.getBody().readNBytes(MAX_BODY_BYTES));
                        } catch (java.io.IOException e) {
                            return Fetch.of(Outcome.OTHER);
                        }
                        String status = body.path("status").asText("");
                        if (status.isBlank()) {
                            return Fetch.of(Outcome.OTHER);
                        }
                        JsonNode error = body.path("error_code");
                        String errorCode = error.isIntegralNumber() ? error.asText() : null;
                        return new Fetch(Outcome.OK, new MessageStatus(
                                status.toLowerCase(Locale.ROOT), errorCode, parseDate(body.path("date_updated").asText(null))));
                    });
        } catch (ResourceAccessException e) {
            com.creneaulibre.backend.config.WrappedErrors.throwIfError(e);
            return Fetch.of(Outcome.TIMEOUT);
        } catch (RuntimeException e) {
            com.creneaulibre.backend.config.WrappedErrors.throwIfError(e);
            return Fetch.of(Outcome.OTHER);
        }
    }

    private static Instant parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return RFC_2822.parse(raw, Instant::from);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
