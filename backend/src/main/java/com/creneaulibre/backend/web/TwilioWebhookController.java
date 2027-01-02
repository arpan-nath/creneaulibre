package com.creneaulibre.backend.web;

import com.creneaulibre.backend.notification.TwilioDeliveryStatusService;
import com.creneaulibre.backend.notification.TwilioWebhookService;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Unauthenticated: the signature of the request proves that it comes from Twilio. */
@RestController
public class TwilioWebhookController {

    /** Replies nothing: Twilio already confirms the opt-outs and opt-ins to the patients. */
    private static final String EMPTY_TWIML = "<Response></Response>";

    private static final MediaType TEXT_XML = new MediaType(MediaType.TEXT_XML, StandardCharsets.UTF_8);

    private final TwilioWebhookService webhooks;
    private final TwilioDeliveryStatusService deliveryStatus;

    public TwilioWebhookController(TwilioWebhookService webhooks, TwilioDeliveryStatusService deliveryStatus) {
        this.webhooks = webhooks;
        this.deliveryStatus = deliveryStatus;
    }

    /** The whole request is needed, because the signature covers its URL and all its parameters. */
    @PostMapping("/api/webhooks/twilio/sms")
    public ResponseEntity<String> receive(HttpServletRequest request) {
        webhooks.receive(request);
        return ResponseEntity.ok().contentType(TEXT_XML).body(EMPTY_TWIML);
    }

    /** Delivery status callbacks set per message via StatusCallback. */
    @PostMapping("/api/webhooks/twilio/status")
    public ResponseEntity<Void> status(HttpServletRequest request) {
        deliveryStatus.receive(request);
        return ResponseEntity.ok().build();
    }
}
