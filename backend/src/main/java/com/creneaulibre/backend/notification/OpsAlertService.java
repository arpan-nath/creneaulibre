package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.notification.DeliveryResult.Outcome;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.security.AdminProperties;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
 * Tells the administrators (ADMIN_EMAILS) that messages could not be delivered: at most one email per window, with
 * counts and error codes only. The details are in the logs (NOTIFICATION_DELIVERY_FAILED).
 *
 * <p>It never uses the outbox, nor reports its own failures to itself: an alert that fails is logged, and that is all.
 * Otherwise, a failure of Resend would cause alerts about the alerts. The counts are in memory, for each instance.
 */
@Component
public class OpsAlertService {

    private static final Logger log = LoggerFactory.getLogger(OpsAlertService.class);

    private record Email(String from, List<String> to, String subject, String text) {
    }

    private final Duration window;
    private final List<String> recipients;
    private final NotificationProperties.Resend resend;
    private final boolean active;
    private final URI url;
    private final RestClient client;
    private final Clock clock;

    /** "channel code" to the number of failures since the last alert. Guarded by this. */
    private final Map<String, Integer> failures = new TreeMap<>();
    /** Guarded by this. */
    private Instant lastAlertAt;

    OpsAlertService(OpsAlertProperties settings, NotificationProperties notifications, AdminProperties admin,
            RestClient.Builder builder, Clock clock) {
        this.window = settings.window();
        this.recipients = List.copyOf(admin.normalizedEmails());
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

    /** Only counts: called by the threads that send the messages. */
    synchronized void recordFailure(Channel channel, String errorCode) {
        if (active) {
            failures.merge(channel + " " + errorCode, 1, Integer::sum);
        }
    }

    /** Called by the scheduler: the failures of a same cancellation are therefore in the same alert. */
    public void sendIfDue() {
        Map<String, Integer> reported;
        synchronized (this) {
            Instant now = clock.instant();
            if (failures.isEmpty() || lastAlertAt != null && now.isBefore(lastAlertAt.plus(window))) {
                return;
            }
            reported = new TreeMap<>(failures);
            // Before the call, and whatever becomes of it: a failed alert is not sent again.
            failures.clear();
            lastAlertAt = now;
        }
        int total = reported.values().stream().mapToInt(Integer::intValue).sum();
        DeliveryResult result = DeliveryClassifier.resend(NotificationHttp.send(client.post()
                .uri(url)
                .headers(headers -> headers.setBearerAuth(resend.apiKey()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new Email(resend.fromEmail(), recipients,
                        "[CréneauLibre] " + total + " message(s) not delivered", text(total, reported))),
                Channel.EMAIL, "Resend (ops alert)"));
        if (result.outcome() != Outcome.SENT) {
            log.error("OPS_ALERT_NOT_SENT failures={} errorCode={}", total, result.errorCode());
        }
    }

    private String text(int total, Map<String, Integer> reported) {
        StringBuilder text = new StringBuilder()
                .append(total).append(" message(s) to patients could not be delivered since the last alert, or since the "
                        + "application started.\n\nBy channel and error code:\n");
        reported.forEach((error, count) -> text.append("- ").append(error).append(": ").append(count).append('\n'));
        return text.append("\nDetails: search the logs of the backend for NOTIFICATION_DELIVERY_FAILED.\n"
                        + "The codes that end in AMBIGUOUS are messages that may have been delivered.\n"
                        + "At most one alert is sent every ").append(window.toMinutes()).append(" minutes.\n")
                .toString();
    }
}
