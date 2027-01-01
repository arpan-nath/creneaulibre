package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Appels HTTP communs aux expéditeurs. Une seule tentative : un échec est journalisé, jamais propagé. */
final class NotificationHttp {

    private static final Logger log = LoggerFactory.getLogger(NotificationHttp.class);

    static final int NO_ERROR_CODE = 0;

    /** Far more than the errors of the providers. */
    private static final int MAX_ERROR_BYTES = 64 * 1024;

    private static final ObjectMapper JSON = new ObjectMapper();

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
     * @return the "code" field of the JSON body of a refusal, or {@link #NO_ERROR_CODE}
     */
    static int send(RestClient.RequestHeadersSpec<?> message, Channel channel, String provider) {
        try {
            // exchange : tous les statuts sont traités ici, y compris 3xx que retrieve() laisserait passer.
            return message.exchange((request, response) -> {
                HttpStatusCode status = response.getStatusCode();
                if (status.is2xxSuccessful()) {
                    return NO_ERROR_CODE;
                }
                // Sans le corps de la réponse, qui cite souvent le destinataire.
                log.warn("Échec d'envoi {} par {} : statut HTTP {}", channel, provider, status.value());
                return errorCode(response.getBody());
            });
        } catch (RuntimeException e) {
            throwIfError(e);
            // Ni destinataire, ni lien, ni message d'exception : il contient l'URL, parfois secrète.
            Throwable cause = e.getCause() == null ? e : e.getCause();
            log.warn("Échec d'envoi {} par {} : {}", channel, provider, cause.getClass().getSimpleName());
            return NO_ERROR_CODE;
        }
    }

    /** The HTTP client of Spring wraps an Error in an IOException. It must shut the application down, not be lost here. */
    private static void throwIfError(RuntimeException e) {
        for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof Error error) {
                throw error;
            }
        }
    }

    private static int errorCode(InputStream body) {
        try {
            return JSON.readTree(body.readNBytes(MAX_ERROR_BYTES)).path("code").asInt(NO_ERROR_CODE);
        } catch (IOException e) {
            // Not JSON. The exception is not logged, since it quotes the body.
            return NO_ERROR_CODE;
        }
    }
}
