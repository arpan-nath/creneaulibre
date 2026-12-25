package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.NotificationProperties.Twilio;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/** SMS par l'API Messages de Twilio. */
class TwilioSmsNotificationSender implements NotificationSender {

    private final RestClient client;
    private final URI url;
    private final String credentials;
    private final String from;

    TwilioSmsNotificationSender(RestClient client, URI baseUrl, Twilio twilio) {
        this.client = client;
        this.url = UriComponentsBuilder.fromUri(baseUrl)
                .pathSegment("2010-04-01", "Accounts", twilio.accountSid(), "Messages.json")
                .build().encode().toUri();
        this.credentials = HttpHeaders.encodeBasicAuth(
                twilio.accountSid(), twilio.authToken(), StandardCharsets.UTF_8);
        this.from = twilio.fromNumber();
    }

    @Override
    public void send(OfferNotification notification) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", notification.recipient());
        form.add("From", from);
        form.add("Body", """
                %s : un créneau s'est libéré pour « %s ». Premier arrivé, premier servi : %s
                Reply STOP to unsubscribe""".formatted(
                notification.clinicName(), notification.serviceName(), notification.claimUrl()));
        NotificationHttp.send(client.post()
                .uri(url)
                .headers(headers -> headers.setBasicAuth(credentials))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form), notification.channel(), "Twilio");
    }
}
