package com.creneaulibre.backend.notification;

import java.net.URI;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/** Confie l'envoi à un service externe (POST JSON). */
class WebhookNotificationSender implements NotificationSender {

    private final RestClient client;
    private final URI url;

    WebhookNotificationSender(RestClient client, URI url) {
        this.client = client;
        this.url = url;
    }

    @Override
    public DeliveryResult send(OfferNotification notification) {
        return DeliveryClassifier.webhook(NotificationHttp.send(client.post()
                .uri(url)
                .headers(headers -> NotificationHttp.setIdempotencyKey(headers, notification))
                .contentType(MediaType.APPLICATION_JSON)
                .body(notification), notification.channel(), "webhook"));
    }
}
