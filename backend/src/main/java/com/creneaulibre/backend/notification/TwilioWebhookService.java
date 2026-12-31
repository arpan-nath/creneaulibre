package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.service.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

/** SMS replies of the patients, forwarded by Twilio. Never logs a phone number nor the text of a message. */
@Service
public class TwilioWebhookService {

    private static final Logger log = LoggerFactory.getLogger(TwilioWebhookService.class);

    static final String SIGNATURE_HEADER = "X-Twilio-Signature";

    /** In the form produced by {@link #keyword}: ARRET also stands for ARRÊT. */
    private static final Set<String> OPT_OUT =
            Set.of("STOP", "ARRET", "UNSUBSCRIBE", "END", "QUIT", "CANCEL", "STOPALL");
    private static final Set<String> OPT_IN = Set.of("START", "UNSTOP");

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final List<String> PROXY_HEADERS =
            List.of("Forwarded", "X-Forwarded-Proto", "X-Forwarded-Host", "X-Forwarded-For");

    private final TwilioSignatureVerifier signatures;
    private final ContactOptOuts optOuts;
    private final String authToken;
    private final String webhookUrl;
    private final String apiBaseUrl;

    TwilioWebhookService(NotificationProperties properties, TwilioSignatureVerifier signatures,
            ContactOptOuts optOuts, @Value("${app.api-public-base-url:}") String apiBaseUrl) {
        this.signatures = signatures;
        this.optOuts = optOuts;
        this.authToken = properties.twilio().authToken();
        this.webhookUrl = properties.twilio().webhookUrl();
        this.apiBaseUrl = apiBaseUrl.strip().replaceAll("/+$", "");
    }

    /**
     * Applies an opt-out or opt-in keyword to the number of the sender; any other message is ignored.
     *
     * @throws ApiException 403 INVALID_SIGNATURE if the request does not come from Twilio
     */
    public void receive(HttpServletRequest request) {
        Map<String, List<String>> form = formOf(request);
        if (!signatures.isValid(signedUrl(request), form, request.getHeader(SIGNATURE_HEADER), authToken)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "INVALID_SIGNATURE", "Signature Twilio absente ou invalide.");
        }
        String from = first(form, "From");
        String keyword = keyword(first(form, "Body"));
        if (OPT_OUT.contains(keyword)) {
            optOuts.optOut(ContactChannel.SMS, from);
            log.info("SMS opt-out received");
        } else if (OPT_IN.contains(keyword)) {
            optOuts.optInSms(from);
            log.info("SMS opt-in received");
        }
    }

    /**
     * The URL that Twilio called. Behind a reverse proxy, the request may show another scheme or host. Choosing the
     * wrong one is harmless: the signature is then refused.
     */
    private String signedUrl(HttpServletRequest request) {
        if (!webhookUrl.isEmpty()) {
            return webhookUrl;
        }
        boolean proxied = PROXY_HEADERS.stream().anyMatch(name -> request.getHeader(name) != null);
        String url = proxied && !apiBaseUrl.isEmpty()
                ? apiBaseUrl + request.getRequestURI() : request.getRequestURL().toString();
        return request.getQueryString() == null ? url : url + "?" + request.getQueryString();
    }

    /** Without the parameters of the query string, which come first and are signed as part of the URL. */
    private static Map<String, List<String>> formOf(HttpServletRequest request) {
        Map<String, List<String>> form = new HashMap<>();
        request.getParameterMap().forEach((name, values) -> form.put(name, new ArrayList<>(List.of(values))));
        UriComponentsBuilder.newInstance().query(request.getQueryString()).build().getQueryParams()
                .forEach((name, values) -> form.computeIfPresent(
                        UriUtils.decode(name, StandardCharsets.UTF_8),
                        (key, all) -> all.size() <= values.size() ? null : all.subList(values.size(), all.size())));
        return form;
    }

    private static String first(Map<String, List<String>> form, String name) {
        return form.getOrDefault(name, List.of("")).getFirst();
    }

    /** Upper case, without accents nor surrounding spaces. */
    private static String keyword(String body) {
        return DIACRITICS.matcher(Normalizer.normalize(body.strip(), Normalizer.Form.NFD)).replaceAll("")
                .toUpperCase(Locale.ROOT);
    }
}
