package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.domain.ConsentTexts;
import com.creneaulibre.backend.notification.NotificationProperties.Resend;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/** Courriels par l'API de Resend. */
class ResendEmailNotificationSender implements NotificationSender {

    private record Email(
            String from, List<String> to, String subject, String text, Map<String, String> headers) {
    }

    private final RestClient client;
    private final URI url;
    private final String apiKey;
    private final String from;

    ResendEmailNotificationSender(RestClient client, URI baseUrl, Resend resend) {
        this.client = client;
        this.url = UriComponentsBuilder.fromUri(baseUrl).pathSegment("emails").build().encode().toUri();
        this.apiKey = resend.apiKey();
        this.from = resend.fromEmail();
    }

    /** By the Idempotency-Key, for 24 hours: https://resend.com/docs/dashboard/emails/idempotency-keys */
    @Override
    public boolean deduplicatesRetries(OfferNotification.Channel channel) {
        return true;
    }

    @Override
    public DeliveryResult send(OfferNotification notification) {
        String subject = ConsentTexts.offerEmailSubject(notification.clinicName());
        String text = ConsentTexts.offerEmail(notification.patientName(), notification.clinicName(),
                notification.serviceName(), notification.claimUrl(), notification.unsubscribeUrl());
        // One-click unsubscription from mail software (RFC 8058).
        Map<String, String> unsubscribe = Map.of(
                "List-Unsubscribe", "<" + notification.oneClickUnsubscribeUrl() + ">",
                "List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
        return DeliveryClassifier.resend(NotificationHttp.send(client.post()
                .uri(url)
                .headers(headers -> {
                    headers.setBearerAuth(apiKey);
                    // Resend sends only once the requests with the same key, for 24 hours.
                    NotificationHttp.setIdempotencyKey(headers, notification);
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(new Email(from, List.of(notification.recipient()), subject, text, unsubscribe)),
                notification.channel(), "Resend"));
    }
}
