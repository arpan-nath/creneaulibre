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
    public void send(OfferNotification notification) {
        NotificationHttp.send(client.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .body(notification), notification.channel(), "webhook");
    }
}
