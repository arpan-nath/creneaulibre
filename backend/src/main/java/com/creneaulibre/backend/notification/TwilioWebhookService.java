package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.consent.InboundOptOut.Type;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.consent.OptOutNotRecordedException;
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

/**
 * SMS replies of the patients, forwarded by Twilio. Never logs a phone number nor the text of a message.
 *
 * <p>With Advanced Opt-Out, whose keywords can be customized, Twilio adds the parameter OptOutType: STOP, START or HELP.
 * It then prevails over the text. See <a href="https://www.twilio.com/docs/messaging/tutorials/advanced-opt-out">Advanced
 * Opt-Out</a>.
 */
@Service
public class TwilioWebhookService {

    private static final Logger log = LoggerFactory.getLogger(TwilioWebhookService.class);

    static final String SIGNATURE_HEADER = "X-Twilio-Signature";

    /** In the form produced by {@link #keyword}: ARRET also stands for ARRÊT. */
    private static final Set<String> OPT_OUT = Set.of(
            "STOP", "ARRET", "UNSUBSCRIBE", "END", "QUIT", "CANCEL", "STOPALL", "REVOKE", "OPTOUT");
    private static final Set<String> OPT_IN = Set.of("START", "UNSTOP", "YES");

    /** What the message means according to Twilio, when it matches a keyword of Advanced Opt-Out. */
    private static final String OPT_OUT_TYPE = "OptOutType";

    /** In the logs and in the grouped alert. */
    static final String STOP_NOT_RECORDED = "STOP_NOT_RECORDED";

    private enum Request { OPT_OUT, OPT_IN, NONE }

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final List<String> PROXY_HEADERS =
            List.of("Forwarded", "X-Forwarded-Proto", "X-Forwarded-Host", "X-Forwarded-For");

    private final TwilioSignatureVerifier signatures;
    private final InboundOptOuts optOuts;
    private final OpsAlertService alerts;
    private final String authToken;
    private final String webhookUrl;
    private final String apiBaseUrl;

    TwilioWebhookService(NotificationProperties properties, TwilioSignatureVerifier signatures,
            InboundOptOuts optOuts, OpsAlertService alerts,
            @Value("${app.api-public-base-url:}") String apiBaseUrl) {
        this.signatures = signatures;
        this.optOuts = optOuts;
        this.alerts = alerts;
        this.authToken = properties.twilio().authToken();
        this.webhookUrl = properties.twilio().webhookUrl();
        this.apiBaseUrl = apiBaseUrl.strip().replaceAll("/+$", "");
    }

    /**
     * Records an opt-out or opt-in keyword of the sender; any other message is ignored. It blocks the messages at once, and
     * OptOutInboxJob applies it to the entries: Twilio never waits for a message being sent. Nothing is logged here, since
     * the number may be on no list.
     *
     * @throws ApiException 403 INVALID_SIGNATURE if the request does not come from Twilio
     */
    public void receive(HttpServletRequest request) {
        Map<String, List<String>> form = formOf(request);
        if (!signatures.isValid(signedUrl(request), form, request.getHeader(SIGNATURE_HEADER), authToken)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "INVALID_SIGNATURE", "Signature Twilio absente ou invalide.");
        }
        String from = first(form, "From");
        switch (requestOf(form)) {
            case OPT_OUT -> optOut(from);
            // If it fails, the patient only keeps receiving nothing.
            case OPT_IN -> optOuts.recordSms(Type.START, from, null);
            case NONE -> { }
        }
    }

    /**
     * {@link InboundOptOuts} has already tried again. Twilio does not: somebody has to know that the patient could still
     * receive messages.
     */
    private void optOut(String from) {
        try {
            optOuts.recordSms(Type.STOP, from, null);
        } catch (RuntimeException e) {
            // Neither the number, the text nor the message of the exception, which could quote them.
            log.error("{} {}", STOP_NOT_RECORDED, OptOutNotRecordedException.typeOf(e));
            alerts.recordFailure(OfferNotification.Channel.SMS, STOP_NOT_RECORDED);
            throw e;
        }
    }

    private static Request requestOf(Map<String, List<String>> form) {
        return switch (keyword(first(form, OPT_OUT_TYPE))) {
            case "STOP" -> Request.OPT_OUT;
            case "START" -> Request.OPT_IN;
            case "HELP" -> Request.NONE;
            default -> {
                String keyword = keyword(first(form, "Body"));
                yield OPT_OUT.contains(keyword) ? Request.OPT_OUT
                        : OPT_IN.contains(keyword) ? Request.OPT_IN : Request.NONE;
            }
        };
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
