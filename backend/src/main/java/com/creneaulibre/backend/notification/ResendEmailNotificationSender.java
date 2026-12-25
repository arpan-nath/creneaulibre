package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.NotificationProperties.Resend;
import java.net.URI;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/** Courriels par l'API de Resend. */
class ResendEmailNotificationSender implements NotificationSender {

    private record Email(String from, List<String> to, String subject, String text) {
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

    @Override
    public void send(OfferNotification notification) {
        // Un objet de courriel tient sur une ligne, contrairement à un nom de clinique saisi librement.
        String subject = "Un créneau s'est libéré – %s".formatted(notification.clinicName()).replaceAll("\\s+", " ");
        String text = """
                Bonjour %s,

                Un créneau s'est libéré à %s pour « %s ».
                Premier arrivé, premier servi. Pour le réserver :

                %s
                """.formatted(notification.patientName(), notification.clinicName(), notification.serviceName(),
                notification.claimUrl());
        NotificationHttp.send(client.post()
                .uri(url)
                .headers(headers -> headers.setBearerAuth(apiKey))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new Email(from, List.of(notification.recipient()), subject, text)),
                notification.channel(), "Resend");
    }
}
