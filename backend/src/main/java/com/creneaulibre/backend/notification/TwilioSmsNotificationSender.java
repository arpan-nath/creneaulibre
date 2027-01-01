package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.consent.InboundOptOut;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.consent.OptOutNotRecordedException;
import com.creneaulibre.backend.domain.ConsentTexts;
import com.creneaulibre.backend.notification.NotificationProperties.Twilio;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/** SMS par l'API Messages de Twilio. An opt-out known to Twilio only is recorded when it refuses a message. */
class TwilioSmsNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(TwilioSmsNotificationSender.class);

    /** The recipient replied STOP: https://www.twilio.com/docs/api/errors/21610 */
    private static final int UNSUBSCRIBED_RECIPIENT = 21610;

    private final RestClient client;
    private final URI url;
    private final String credentials;
    private final String from;
    private final String statusCallbackUrl;
    private final InboundOptOuts optOuts;
    private final OpsAlertService alerts;

    TwilioSmsNotificationSender(RestClient client, URI baseUrl, Twilio twilio, InboundOptOuts optOuts,
            OpsAlertService alerts) {
        this(client, baseUrl, twilio, "", optOuts, alerts);
    }

    TwilioSmsNotificationSender(RestClient client, URI baseUrl, Twilio twilio, String statusCallbackUrl,
            InboundOptOuts optOuts, OpsAlertService alerts) {
        this.client = client;
        this.url = UriComponentsBuilder.fromUri(baseUrl)
                .pathSegment("2010-04-01", "Accounts", twilio.accountSid(), "Messages.json")
                .build().encode().toUri();
        this.credentials = HttpHeaders.encodeBasicAuth(
                twilio.accountSid(), twilio.authToken(), StandardCharsets.UTF_8);
        this.from = twilio.fromNumber();
        this.statusCallbackUrl = statusCallbackUrl == null ? "" : statusCallbackUrl.strip();
        this.optOuts = optOuts;
        this.alerts = alerts;
    }

    @Override
    public DeliveryResult send(OfferNotification notification) {
        return send(notification, Runnable::run);
    }

    @Override
    public DeliveryResult send(OfferNotification notification, Consumer<Runnable> afterRelease) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", notification.recipient());
        form.add("From", from);
        form.add("Body", ConsentTexts.offerSms(
                notification.clinicName(), notification.serviceName(), notification.claimUrl()));
        if (!statusCallbackUrl.isEmpty()) {
            form.add("StatusCallback", statusCallbackUrl);
        }
        HttpReply reply = NotificationHttp.send(client.post()
                .uri(url)
                .headers(headers -> headers.setBasicAuth(credentials))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form), notification.channel(), "Twilio", true);
        if (reply.code() == UNSUBSCRIBED_RECIPIENT) {
            afterRelease.accept(() -> recordOptOut(notification));
        }
        return DeliveryClassifier.twilio(reply);
    }

    private void recordOptOut(OfferNotification notification) {
        log.warn("Twilio error {}, recording the opt-out: entry {}",
                UNSUBSCRIBED_RECIPIENT, notification.waitlistEntryId());
        try {
            optOuts.recordSms(InboundOptOut.Type.CARRIER_21610, notification.recipient(),
                    notification.waitlistEntryId());
        } catch (RuntimeException e) {
            // Not the message, which could contain the phone number. Twilio will report it again next time.
            log.error("{} entry {}: {}", OpsAlertService.CARRIER_OPT_OUT_NOT_RECORDED,
                    notification.waitlistEntryId(), OptOutNotRecordedException.typeOf(e));
            // The failure of the message itself is not alerted, since the patient chose it: nobody would know.
            alerts.recordFailure(notification.channel(), OpsAlertService.CARRIER_OPT_OUT_NOT_RECORDED);
        }
    }
}
