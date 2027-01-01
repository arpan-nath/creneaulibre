package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.NotificationProperties.Twilio;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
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

    /** @param errorCode Twilio error code, digits only; null without any */
    record MessageStatus(String status, String errorCode) {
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

    /** @return empty if Twilio did not answer 2xx with a readable status: tried again at a later run */
    Optional<MessageStatus> fetch(String sid) {
        if (sid == null || !SAFE_SID.matcher(sid).matches()) {
            return Optional.empty();
        }
        URI url = UriComponentsBuilder.fromUri(baseUrl)
                .pathSegment("2010-04-01", "Accounts", accountSid, "Messages", sid + ".json")
                .build().encode().toUri();
        try {
            return client.get().uri(url)
                    .headers(headers -> headers.setBasicAuth(credentials))
                    .exchange((request, response) -> {
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            return Optional.<MessageStatus>empty();
                        }
                        JsonNode body;
                        try {
                            body = JSON.readTree(response.getBody().readNBytes(MAX_BODY_BYTES));
                        } catch (java.io.IOException e) {
                            return Optional.<MessageStatus>empty();
                        }
                        String status = body.path("status").asText("");
                        if (status.isBlank()) {
                            return Optional.<MessageStatus>empty();
                        }
                        JsonNode code = body.path("error_code");
                        String errorCode = code.isIntegralNumber() ? code.asText() : null;
                        return Optional.of(new MessageStatus(status.toLowerCase(Locale.ROOT), errorCode));
                    });
        } catch (RuntimeException e) {
            com.creneaulibre.backend.config.WrappedErrors.throwIfError(e);
            return Optional.empty();
        }
    }
}
