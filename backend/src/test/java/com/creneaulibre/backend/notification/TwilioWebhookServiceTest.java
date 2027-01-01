package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.creneaulibre.backend.consent.InboundOptOut.Type;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.notification.NotificationProperties.Resend;
import com.creneaulibre.backend.notification.NotificationProperties.Twilio;
import com.creneaulibre.backend.service.ApiException;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** Which URL the signature is expected to cover; the other rules are tested by TwilioWebhookApiTest. */
class TwilioWebhookServiceTest {

    private static final String TOKEN = "twilio-secret";
    private static final String PATH = "/api/webhooks/twilio/sms";
    private static final String PUBLIC_URL = "https://api.creneaulibre.ca" + PATH;
    private static final Map<String, String> STOP = Map.of("From", "+15145550199", "Body", "STOP");

    private final InboundOptOuts optOuts = mock();

    @Test
    void usesTheUrlOfTheRequestByDefault() throws Exception {
        accepts(service(TOKEN, "", "https://api.creneaulibre.ca/"), request("http://localhost" + PATH));
        refuses(service(TOKEN, "", "https://api.creneaulibre.ca/"), request(PUBLIC_URL));
    }

    /** Twilio signs the public URL, whereas the application sees the one used by the reverse proxy. */
    @Test
    void usesThePublicUrlBehindAReverseProxy() throws Exception {
        for (String header : new String[] {"X-Forwarded-Proto", "X-Forwarded-Host", "X-Forwarded-For", "Forwarded"}) {
            MockHttpServletRequest request = request(PUBLIC_URL);
            request.addHeader(header, "https");
            accepts(service(TOKEN, "", "https://api.creneaulibre.ca/"), request);
        }
        MockHttpServletRequest request = request("http://localhost" + PATH);
        request.addHeader("X-Forwarded-Proto", "https");
        accepts(service(TOKEN, "", " "), request);
    }

    @Test
    void usesTheConfiguredUrlFirst() throws Exception {
        String configured = "https://hooks.example.com/sms?key=1";
        MockHttpServletRequest request = request(configured);
        request.addHeader("X-Forwarded-Proto", "https");
        accepts(service(TOKEN, configured, "https://api.creneaulibre.ca"), request);
        refuses(service(TOKEN, configured, "https://api.creneaulibre.ca"), request(PUBLIC_URL));
    }

    /** The query string is signed with the URL, not as a parameter of the form. */
    @Test
    void theQueryStringIsOnlyPartOfTheUrl() throws Exception {
        MockHttpServletRequest request = request("http://localhost" + PATH + "?key=a%20b");
        request.setQueryString("key=a%20b");
        request.addParameter("key", "a b");

        accepts(service(TOKEN, "", ""), request);
    }

    @Test
    void refusesEverythingWithoutAnAuthToken() throws Exception {
        MockHttpServletRequest request = request("http://localhost" + PATH);

        assertThatThrownBy(() -> service("", "", "").receive(request))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(403);
                    assertThat(e.getCode()).isEqualTo("INVALID_SIGNATURE");
                });
        verifyNoInteractions(optOuts);
    }

    private void accepts(TwilioWebhookService service, MockHttpServletRequest request) {
        assertThatCode(() -> service.receive(request)).doesNotThrowAnyException();
        verify(optOuts, org.mockito.Mockito.atLeastOnce()).recordSms(Type.STOP, "+15145550199", null);
    }

    private void refuses(TwilioWebhookService service, MockHttpServletRequest request) {
        org.mockito.Mockito.clearInvocations(optOuts);
        assertThatThrownBy(() -> service.receive(request)).isInstanceOf(ApiException.class);
        verify(optOuts, org.mockito.Mockito.never()).recordSms(any(), any(), any());
    }

    private static MockHttpServletRequest request(String signedUrl) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", PATH);
        request.setContentType("application/x-www-form-urlencoded");
        STOP.forEach(request::addParameter);
        request.addHeader("X-Twilio-Signature", TwilioSignatures.sign(TOKEN, signedUrl, STOP));
        return request;
    }

    private TwilioWebhookService service(String authToken, String webhookUrl, String apiBaseUrl) {
        NotificationProperties properties = new NotificationProperties("", Duration.ZERO, Duration.ZERO,
                new Twilio("", authToken, "", "", webhookUrl), new Resend("", "", ""), false);
        return new TwilioWebhookService(properties, new TwilioSignatureVerifier(), optOuts, mock(), apiBaseUrl);
    }
}
