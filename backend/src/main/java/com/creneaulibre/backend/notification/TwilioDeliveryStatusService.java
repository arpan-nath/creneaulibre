package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.NotificationOutbox.StatusUpdate;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.consent.OptOutNotRecordedException;
import com.creneaulibre.backend.consent.OptOutTimeoutException;
import com.creneaulibre.backend.service.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

/**
 * Handles Twilio SMS delivery status callbacks ({@code POST /api/webhooks/twilio/status}).
 *
 * <p>Validates {@code X-Twilio-Signature}, applies monotonic state transitions on {@code notification_outbox},
 * returns 200 for unknown SIDs without logging PII, throws {@link DeliveryStatusNotRecordedException} (503
 * SERVICE_BUSY) when the database is busy so Twilio retries, and feeds {@code NOTIFICATION_DELIVERY_FAILED} on
 * {@code UNDELIVERED} or {@code FAILED}.
 */
@Service
public class TwilioDeliveryStatusService {

    private static final Logger log = LoggerFactory.getLogger(TwilioDeliveryStatusService.class);

    static final String SIGNATURE_HEADER = TwilioWebhookService.SIGNATURE_HEADER;

    /** Twilio error codes are numeric (5 digits); capped at 8 digits so a 10-digit phone number can never pass. */
    private static final Pattern SAFE_ERROR_CODE = Pattern.compile("^[0-9]{1,8}$");
    private static final Pattern SAFE_SID = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    /** The recipient opted out, as reported by the carrier in a delivery status. */
    static final String CARRIER_OPT_OUT = "21610";

    /** One log line for this many callbacks whose SID matches no row. */
    static final long UNKNOWN_SID_LOG_EVERY = 100;

    private static final List<String> PROXY_HEADERS =
            List.of("Forwarded", "X-Forwarded-Proto", "X-Forwarded-Host", "X-Forwarded-For");

    private final TwilioSignatureVerifier signatures;
    private final NotificationOutbox outbox;
    private final OpsAlertService alerts;
    private final Clock clock;
    private final TwilioDeliveryRecorder recorder;
    private final AtomicLong unknownSids = new AtomicLong();
    private final String authToken;
    private final String apiBaseUrl;

    TwilioDeliveryStatusService(NotificationProperties properties, TwilioSignatureVerifier signatures,
            NotificationOutbox outbox, OpsAlertService alerts, Clock clock, TwilioDeliveryRecorder recorder,
            @Value("${app.api-public-base-url:}") String apiBaseUrl) {
        this.signatures = signatures;
        this.outbox = outbox;
        this.alerts = alerts;
        this.clock = clock;
        this.recorder = recorder;
        this.authToken = properties.twilio().authToken();
        this.apiBaseUrl = apiBaseUrl.strip().replaceAll("/+$", "");
    }

    /**
     * @throws ApiException 403 INVALID_SIGNATURE if the request does not come from Twilio
     * @throws DeliveryStatusNotRecordedException mapped to 503 SERVICE_BUSY when the database is busy
     */
    public void receive(HttpServletRequest request) {
        Map<String, List<String>> form = formOf(request);
        if (!signatures.isValid(signedUrl(request), form, request.getHeader(SIGNATURE_HEADER), authToken)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "INVALID_SIGNATURE", "Signature Twilio absente ou invalide.");
        }
        String sid = sanitizeSid(firstNonBlank(form, "MessageSid", "SmsSid"));
        if (sid == null) {
            return;
        }
        Optional<DeliveryStatus> nextStatus = DeliveryStatus.fromTwilio(
                firstNonBlank(form, "MessageStatus", "SmsStatus"));
        if (nextStatus.isEmpty()) {
            return;
        }
        DeliveryStatus target = nextStatus.get();
        String errorCode = target.isFailure() ? sanitizeErrorCode(firstNonBlank(form, "ErrorCode")) : null;

        StatusUpdate update;
        try {
            update = recorder.record(sid, target, errorCode);
            if (CARRIER_OPT_OUT.equals(errorCode) && update.found()) {
                recorder.recordCarrierOptOut(sid);
            }
        } catch (DataAccessException | TransactionException | OptOutNotRecordedException | OptOutTimeoutException e) {
            // Twilio retries a 503 thanks to the connection overrides of the StatusCallback, and the reconciliation
            // reads the status again later anyway.
            throw new DeliveryStatusNotRecordedException(e);
        }

        if (!update.found()) {
            // A callback that arrived before the SID was stored, or of a message sent by another application. Counted,
            // and logged once every UNKNOWN_SID_LOG_EVERY times, without the SID.
            long count = unknownSids.incrementAndGet();
            if (count % UNKNOWN_SID_LOG_EVERY == 1) {
                log.info("DELIVERY_STATUS_UNKNOWN_SID count={}", count);
            }
        }
    }

    /** Number of signed callbacks whose SID matched no row, since the start. */
    public long unknownSidCount() {
        return unknownSids.get();
    }

    private String signedUrl(HttpServletRequest request) {
        boolean proxied = PROXY_HEADERS.stream().anyMatch(name -> request.getHeader(name) != null);
        String url = proxied && !apiBaseUrl.isEmpty()
                ? apiBaseUrl + request.getRequestURI() : request.getRequestURL().toString();
        return request.getQueryString() == null ? url : url + "?" + request.getQueryString();
    }

    private static Map<String, List<String>> formOf(HttpServletRequest request) {
        Map<String, List<String>> form = new HashMap<>();
        request.getParameterMap().forEach((name, values) -> form.put(name, new ArrayList<>(List.of(values))));
        UriComponentsBuilder.newInstance().query(request.getQueryString()).build().getQueryParams()
                .forEach((name, values) -> form.computeIfPresent(
                        UriUtils.decode(name, StandardCharsets.UTF_8),
                        (key, all) -> all.size() <= values.size() ? null : all.subList(values.size(), all.size())));
        return form;
    }

    private static String firstNonBlank(Map<String, List<String>> form, String... names) {
        for (String name : names) {
            List<String> values = form.get(name);
            if (values != null && !values.isEmpty() && values.getFirst() != null && !values.getFirst().isBlank()) {
                return values.getFirst().strip();
            }
        }
        return null;
    }

    private static String sanitizeSid(String raw) {
        return raw != null && SAFE_SID.matcher(raw).matches() ? raw : null;
    }

    private static String sanitizeErrorCode(String raw) {
        return raw != null && SAFE_ERROR_CODE.matcher(raw).matches() ? raw : null;
    }
}
