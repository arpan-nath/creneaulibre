package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.consent.InboundOptOut;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.notification.NotificationOutbox.SmsRecipient;
import com.creneaulibre.backend.notification.NotificationOutbox.StatusUpdate;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import java.time.Clock;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The only way a Twilio delivery status is stored, whether a callback brought it or the reconciliation read it: the
 * monotonic update of the outbox row, then the grouped {@code NOTIFICATION_DELIVERY_FAILED} alert when the status became
 * UNDELIVERED or FAILED.
 */
@Component
public class TwilioDeliveryRecorder {

    private static final Logger log = LoggerFactory.getLogger(TwilioDeliveryRecorder.class);

    private final NotificationOutbox outbox;
    private final OpsAlertService alerts;
    private final InboundOptOuts optOuts;
    private final Clock clock;

    TwilioDeliveryRecorder(NotificationOutbox outbox, OpsAlertService alerts, InboundOptOuts optOuts, Clock clock) {
        this.outbox = outbox;
        this.alerts = alerts;
        this.optOuts = optOuts;
        this.clock = clock;
    }

    public StatusUpdate record(String sid, DeliveryStatus status, String errorCode) {
        StatusUpdate update = outbox.recordDeliveryStatus(sid, status, errorCode, clock.instant());
        if (update.applied() && status.isFailure()) {
            String alertCode = errorCode != null ? "TWILIO_" + errorCode : "TWILIO_" + status.name();
            log.error("NOTIFICATION_DELIVERY_FAILED outboxId={} offerId={} clinicId={} channel=SMS deliveryStatus={}"
                    + " errorCode={}", update.outboxId(), update.offerId(), update.clinicId(), status.name(), alertCode);
            alerts.recordFailure(Channel.SMS, alertCode);
        }
        return update;
    }

    /**
     * Twilio error 21610: the recipient replied STOP. Recorded in the inbox, as when Twilio refuses the sending, so that
     * it blocks the messages at once and is then applied to the entries (rule 2).
     */
    public void recordCarrierOptOut(String sid) {
        Optional<SmsRecipient> recipient = outbox.findSmsRecipient(sid);
        if (recipient.isEmpty() || recipient.get().phone() == null) {
            return;
        }
        log.warn("Twilio error 21610 reported by a delivery status: entry {}", recipient.get().waitlistEntryId());
        optOuts.recordSms(InboundOptOut.Type.CARRIER_21610, recipient.get().phone(), recipient.get().waitlistEntryId());
    }
}
