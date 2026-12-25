package com.creneaulibre.backend.notification;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Confie l'envoi à un service externe (POST JSON). Une seule tentative : un échec est journalisé, jamais propagé. */
class WebhookNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(WebhookNotificationSender.class);

    private final RestClient client;
    private final URI url;

    WebhookNotificationSender(RestClient.Builder builder, URI url, Duration connectTimeout, Duration readTimeout) {
        // HttpClient ne suit pas les redirections par défaut ; HTTP/1.1 évite la négociation h2c en clair.
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build());
        requests.setReadTimeout(readTimeout);
        this.client = builder.requestFactory(requests).build();
        this.url = url;
    }

    @Override
    public void send(OfferNotification notification) {
        try {
            // exchange : tous les statuts sont traités ici, y compris 3xx que retrieve() laisserait passer.
            HttpStatusCode status = client.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(notification)
                    .exchange((request, response) -> response.getStatusCode());
            if (!status.is2xxSuccessful()) {
                log.warn("Échec d'envoi {} par webhook : statut HTTP {}", notification.channel(), status.value());
            }
        } catch (RuntimeException e) {
            // Ni destinataire, ni lien, ni message d'exception : il contient l'URL du webhook, souvent secrète.
            Throwable cause = e.getCause() == null ? e : e.getCause();
            log.warn("Échec d'envoi {} par webhook : {}", notification.channel(), cause.getClass().getSimpleName());
        }
    }
}
