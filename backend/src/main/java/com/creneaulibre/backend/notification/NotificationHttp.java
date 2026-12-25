package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.OfferNotification.Channel;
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

    /** @param provider nom affiché dans les journaux */
    static void send(RestClient.RequestHeadersSpec<?> message, Channel channel, String provider) {
        try {
            // exchange : tous les statuts sont traités ici, y compris 3xx que retrieve() laisserait passer.
            HttpStatusCode status = message.exchange((request, response) -> response.getStatusCode());
            if (!status.is2xxSuccessful()) {
                // Sans le corps de la réponse, qui cite souvent le destinataire.
                log.warn("Échec d'envoi {} par {} : statut HTTP {}", channel, provider, status.value());
            }
        } catch (RuntimeException e) {
            // Ni destinataire, ni lien, ni message d'exception : il contient l'URL, parfois secrète.
            Throwable cause = e.getCause() == null ? e : e.getCause();
            log.warn("Échec d'envoi {} par {} : {}", channel, provider, cause.getClass().getSimpleName());
        }
    }
}
