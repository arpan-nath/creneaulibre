package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.DeliveryResult.Outcome;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.security.AdminProperties;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Tells the administrators (ADMIN_EMAILS) that messages could not be delivered: at most one email per window to each of
 * them, with counts and error codes only. Each one gets their own email, and does not see the addresses of the others.
 * The details are in the logs (NOTIFICATION_DELIVERY_FAILED).
 *
 * <p>It never uses the outbox, nor reports its own failures to itself: otherwise, a failure of Resend would cause alerts
 * about the alerts. An alert that fails is logged, and its counts are in the alert of the next window.
 *
 * <p>The window and the counts are in memory, for each instance of the application: with two instances, an administrator
 * can receive two alerts per window, each about the failures of one instance. A restart loses the counts, not the logs.
 */
@Component
public class OpsAlertService {

    private static final Logger log = LoggerFactory.getLogger(OpsAlertService.class);

    /** In the logs and in the alert: the unsubscribe link of an email was used in vain. */
    public static final String UNSUBSCRIBE_NOT_RECORDED = "UNSUBSCRIBE_NOT_RECORDED";

    /** Same: Twilio refused an SMS with the error 21610, and the opt-out that it tells could not be recorded. */
    static final String CARRIER_OPT_OUT_NOT_RECORDED = "CARRIER_OPT_OUT_NOT_RECORDED";

    private record Email(String from, List<String> to, String subject, String text) {
    }

    private final Duration window;
    private final NotificationProperties.Resend resend;
    private final boolean active;
    private final URI url;
    private final RestClient client;
    private final Clock clock;

    /** For each recipient, "channel code" to the number of failures not reported to them yet. Guarded by this. */
    private final Map<String, Map<String, Integer>> failures = new LinkedHashMap<>();
    /** Guarded by this. */
    private Instant lastAlertAt;

    OpsAlertService(OpsAlertProperties settings, NotificationProperties notifications, AdminProperties admin,
            RestClient.Builder builder, Clock clock) {
        this.window = settings.window();
        List<String> recipients = List.copyOf(admin.normalizedEmails());
        recipients.forEach(recipient -> failures.put(recipient, new TreeMap<>()));
        this.resend = notifications.resend();
        this.clock = clock;
        boolean complete = !recipients.isEmpty() && resend.missingVariables().isEmpty();
        this.active = settings.emailEnabled() && complete;
        if (settings.emailEnabled() && !complete) {
            log.warn("OPS_ALERT_EMAIL_ENABLED=true has no effect without ADMIN_EMAILS, RESEND_API_KEY and "
                    + "RESEND_FROM_EMAIL: nobody is alerted when messages cannot be delivered");
        }
        // The URL is already validated by NotificationConfig when Resend is configured.
        this.url = active ? UriComponentsBuilder.fromUriString(resend.baseUrl()).pathSegment("emails").build().encode()
                .toUri() : null;
        this.client = active ? NotificationHttp.client(
                builder, notifications.connectTimeout(), notifications.readTimeout()) : null;
    }

    /** Only counts: called by the threads that send the messages, and by the requests of the patients. */
    public synchronized void recordFailure(Channel channel, String errorCode) {
        if (active) {
            failures.values().forEach(counts -> counts.merge(channel + " " + errorCode, 1, Integer::sum));
        }
    }

    /** Called by the scheduler: the failures of a same cancellation are therefore in the same alert. */
    public void sendIfDue() {
        Map<String, Map<String, Integer>> due = new LinkedHashMap<>();
        synchronized (this) {
            Instant now = clock.instant();
            failures.forEach((recipient, counts) -> {
                if (!counts.isEmpty()) {
                    due.put(recipient, new TreeMap<>(counts));
                }
            });
            if (due.isEmpty() || lastAlertAt != null && now.isBefore(lastAlertAt.plus(window))) {
                return;
            }
            // Before the calls, and whatever becomes of them: a failed alert waits for the next window.
            lastAlertAt = now;
        }
        due.forEach((recipient, reported) -> {
            if (send(recipient, reported)) {
                forget(recipient, reported);
            }
        });
    }

    /** Only once they are reported, and not the failures recorded during the call. */
    private synchronized void forget(String recipient, Map<String, Integer> reported) {
        Map<String, Integer> counts = failures.get(recipient);
        reported.forEach((error, count) -> counts.computeIfPresent(
                error, (key, current) -> current.equals(count) ? null : current - count));
    }

    private boolean send(String recipient, Map<String, Integer> reported) {
        int total = reported.values().stream().mapToInt(Integer::intValue).sum();
        DeliveryResult result = DeliveryClassifier.resend(NotificationHttp.send(client.post()
                .uri(url)
                .headers(headers -> headers.setBearerAuth(resend.apiKey()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new Email(resend.fromEmail(), List.of(recipient),
                        "[CréneauLibre] " + total + " message(s) not delivered", text(total, reported))),
                Channel.EMAIL, "Resend (ops alert)"));
        if (result.outcome() != Outcome.SENT) {
            log.error("OPS_ALERT_NOT_SENT failures={} errorCode={}", total, result.errorCode());
            return false;
        }
        return true;
    }

    private String text(int total, Map<String, Integer> reported) {
        StringBuilder text = new StringBuilder()
                .append(total).append(" message(s) to patients could not be delivered since the last alert, or since the "
                        + "application started.\n\nBy channel and error code:\n");
        reported.forEach((error, count) -> text.append("- ").append(error).append(": ").append(count).append('\n'));
        if (reported.keySet().stream().anyMatch(error -> error.endsWith(" " + TwilioWebhookService.STOP_NOT_RECORDED))) {
            text.append("\nSTOP_NOT_RECORDED is not a message, but a STOP reply that could not be recorded: this patient "
                    + "can still receive SMS messages. Search the logs for STOP_NOT_RECORDED, then the messages received "
                    + "at that time in the Twilio console.\n");
        }
        if (reported.keySet().stream().anyMatch(error -> error.endsWith(" " + UNSUBSCRIBE_NOT_RECORDED))) {
            text.append("\nUNSUBSCRIBE_NOT_RECORDED is not a message, but an unsubscription that could not be recorded: "
                    + "this patient can still receive emails, unless they tried again. Search the logs for "
                    + "UNSUBSCRIBE_NOT_RECORDED to know when.\n");
        }
        if (reported.keySet().stream().anyMatch(error -> error.endsWith(" " + CARRIER_OPT_OUT_NOT_RECORDED))) {
            text.append("\nCARRIER_OPT_OUT_NOT_RECORDED is not a message, but an opt-out that Twilio reported (error 21610) "
                    + "and that could not be recorded. Twilio still blocks the SMS to this patient, and reports it again at "
                    + "the next one.\n");
        }
        if (reported.keySet().stream().anyMatch(error -> error.endsWith(" " + OptOutInboxJob.OPT_OUT_DELAYED))) {
            text.append("\nOPT_OUT_DELAYED is not a message, but opt-outs received and still not applied to the waitlists. "
                    + "Each of them already blocks the messages, but the clinics do not see it. It is counted once each time "
                    + "it is reported, whatever the number of patients, which is in the logs. Search them for "
                    + "OPT_OUT_DELAYED and OPT_OUT_NOT_APPLIED, then follow docs/DEPLOYMENT.md, section 7.\n");
        }
        return text.append("\nDetails: search the logs of the backend for NOTIFICATION_DELIVERY_FAILED.\n"
                        + "The codes that end in AMBIGUOUS are messages that may have been delivered.\n"
                        + "Each instance of the backend sends at most one alert every ")
                .append(window.toMinutes()).append(" minutes.\n")
                .toString();
    }
}
