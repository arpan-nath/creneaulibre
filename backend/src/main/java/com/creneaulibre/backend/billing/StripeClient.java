package com.creneaulibre.backend.billing;

import com.creneaulibre.backend.config.WrappedErrors;
import com.creneaulibre.backend.service.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/** The only two calls made to the Stripe API: both create a session hosted by Stripe and return its URL. */
@Component
class StripeClient {

    private static final Logger log = LoggerFactory.getLogger(StripeClient.class);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    private final RestClient client;
    private final StripeProperties properties;

    StripeClient(RestClient.Builder builder, StripeProperties properties,
            @Value("${app.stripe.timeout}") Duration readTimeout) {
        // HttpClient does not follow redirects by default; HTTP/1.1 avoids the clear-text h2c negotiation.
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .build());
        requests.setReadTimeout(readTimeout);
        this.client = builder.clone().requestFactory(requests).build();
        this.properties = properties;
    }

    String createCheckoutSession(MultiValueMap<String, String> form) {
        return createSession("/v1/checkout/sessions", form);
    }

    String createPortalSession(MultiValueMap<String, String> form) {
        return createSession("/v1/billing_portal/sessions", form);
    }

    /** @throws ApiException 502 if Stripe is unreachable, refuses the request or returns no URL */
    private String createSession(String path, MultiValueMap<String, String> form) {
        String url;
        try {
            url = client.post()
                    .uri(URI.create(properties.apiBaseUrl() + path))
                    .headers(headers -> headers.setBearerAuth(properties.secretKey()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(form)
                    .exchange((request, response) -> {
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            // Without the body, which may quote the email address or part of the key. The request id
                            // is enough to find the details in the Stripe dashboard.
                            log.error("Stripe refused {}: HTTP {}, request id {}", path,
                                    response.getStatusCode().value(), response.getHeaders().getFirst("Request-Id"));
                            return null;
                        }
                        JsonNode body = response.bodyTo(JsonNode.class);
                        return body == null ? null : body.path("url").textValue();
                    });
        } catch (RuntimeException e) {
            WrappedErrors.throwIfError(e);
            Throwable cause = e.getCause() == null ? e : e.getCause();
            log.error("Stripe call {} failed: {}", path, cause.getClass().getSimpleName());
            throw unavailable();
        }
        if (url == null || url.isBlank()) {
            log.error("Stripe call {} returned no session URL", path);
            throw unavailable();
        }
        return url;
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "BILLING_PROVIDER_ERROR",
                "Le service de paiement est indisponible. Veuillez réessayer plus tard.");
    }
}
