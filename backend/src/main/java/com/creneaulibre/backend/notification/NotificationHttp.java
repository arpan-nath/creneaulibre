package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.config.WrappedErrors;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.time.Duration;
import javax.net.ssl.SSLHandshakeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Appels HTTP communs aux expéditeurs. Une seule tentative : un échec est journalisé, jamais propagé. What to do next is
 * decided from the {@link HttpReply}.
 */
final class NotificationHttp {

    private static final Logger log = LoggerFactory.getLogger(NotificationHttp.class);

    static final int NO_ERROR_CODE = 0;

    /** Far more than the errors of the providers. */
    private static final int MAX_ERROR_BYTES = 64 * 1024;

    private static final ObjectMapper JSON = new ObjectMapper();
    /** Strict provider message identifier format (e.g. Twilio SM...): rejects anything that could contain PII. */
    private static final java.util.regex.Pattern SAFE_MESSAGE_ID =
            java.util.regex.Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    private NotificationHttp() {
    }

    /** @param builder non modifié : chaque expéditeur a son propre client */
    static RestClient client(RestClient.Builder builder, Duration connectTimeout, Duration readTimeout) {
        // HttpClient ne suit pas les redirections par défaut ; HTTP/1.1 évite la négociation h2c en clair.
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build());
        requests.setReadTimeout(readTimeout);
        return builder.clone().requestFactory(requests).build();
    }

    /**
     * @param provider nom affiché dans les journaux
     */
    static HttpReply send(RestClient.RequestHeadersSpec<?> message, Channel channel, String provider) {
        return send(message, channel, provider, false);
    }

    /**
     * @param twilioMessageId true only for Twilio, whose answer carries the SID of the message; the body of another
     *     provider is not read for an id
     */
    static HttpReply send(RestClient.RequestHeadersSpec<?> message, Channel channel, String provider,
            boolean twilioMessageId) {
        try {
            // exchange : tous les statuts sont traités ici, y compris 3xx que retrieve() laisserait passer.
            return message.exchange((request, response) -> {
                HttpStatusCode status = response.getStatusCode();
                if (status.is2xxSuccessful()) {
                    String sid = twilioMessageId ? extractMessageId(error(response.getBody())) : null;
                    return HttpReply.answered(status.value(), NO_ERROR_CODE, "", null, sid);
                }
                // Sans le corps de la réponse, qui cite souvent le destinataire.
                log.warn("Échec d'envoi {} par {} : statut HTTP {}", channel, provider, status.value());
                JsonNode error = error(response.getBody());
                return HttpReply.answered(status.value(), error.path("code").asInt(NO_ERROR_CODE),
                        error.path("name").asText(error.path("type").asText("")),
                        response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
            });
        } catch (RuntimeException e) {
            WrappedErrors.throwIfError(e);
            // Ni destinataire, ni lien, ni message d'exception : il contient l'URL, parfois secrète.
            Throwable cause = e.getCause() == null ? e : e.getCause();
            log.warn("Échec d'envoi {} par {} : {}", channel, provider, cause.getClass().getSimpleName());
            return HttpReply.withoutAnswer(!neverConnected(e));
        }
    }

    static void setIdempotencyKey(HttpHeaders headers, OfferNotification notification) {
        if (notification.idempotencyKey() != null) {
            headers.set("Idempotency-Key", notification.idempotencyKey());
        }
    }

    /** Only the failures that certainly come before the request is sent. Any other one, including a timeout, may not. */
    private static boolean neverConnected(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConnectException || cause instanceof HttpConnectTimeoutException
                    || cause instanceof UnknownHostException || cause instanceof UnresolvedAddressException
                    || cause instanceof NoRouteToHostException || cause instanceof SSLHandshakeException) {
                return true;
            }
        }
        return false;
    }

    private static String extractMessageId(JsonNode body) {
        String sid = body.path("sid").asText("").strip();
        return SAFE_MESSAGE_ID.matcher(sid).matches() ? sid : null;
    }

    private static JsonNode error(InputStream body) {
        try {
            return JSON.readTree(body.readNBytes(MAX_ERROR_BYTES));
        } catch (IOException e) {
            // Not JSON, or cut. The exception is not logged, since it quotes the body.
            return MissingNode.getInstance();
        }
    }
}
