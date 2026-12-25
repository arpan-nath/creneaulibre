package com.creneaulibre.backend.web;

import com.creneaulibre.backend.billing.StripeWebhookService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Unauthenticated: the signature of the request proves that it comes from Stripe. */
@RestController
public class StripeWebhookController {

    public record WebhookResponse(boolean received) {
    }

    private final StripeWebhookService webhooks;

    public StripeWebhookController(StripeWebhookService webhooks) {
        this.webhooks = webhooks;
    }

    /** The body is taken as raw bytes, because the signature covers them exactly. */
    @PostMapping("/api/webhooks/stripe")
    public WebhookResponse receive(@RequestBody(required = false) byte[] payload,
            @RequestHeader(name = "Stripe-Signature", required = false) String signature) {
        webhooks.receive(payload == null ? new byte[0] : payload, signature);
        return new WebhookResponse(true);
    }
}
