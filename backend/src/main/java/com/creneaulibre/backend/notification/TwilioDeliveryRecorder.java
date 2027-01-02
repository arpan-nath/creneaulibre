package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.consent.InboundOptOut;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.consent.OptOutDeadline;
import com.creneaulibre.backend.consent.OptOutNotRecordedException;
import com.creneaulibre.backend.notification.NotificationOutbox.SmsRecipient;
import com.creneaulibre.backend.notification.NotificationOutbox.StatusUpdate;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import java.time.Clock;
import java.time.Instant;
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
        return record(sid, status, errorCode, null);
    }

    /**
     * @param deliveredAt {@code date_updated} of Twilio when the reconciliation read a DELIVERED status; null for a
     *     callback, whose reception is the delivery time
     */
    public StatusUpdate record(String sid, DeliveryStatus status, String errorCode, Instant deliveredAt) {
        boolean carrierOptOut = CARRIER_OPT_OUT.equals(errorCode) && status.isFailure();
        if (carrierOptOut && outbox.findSmsRecipient(sid).isPresent()) {
            // Before the terminal status: if the opt-out cannot be recorded, the status stays open, and the row is
            // tried again by the next callback or by the reconciliation.
            // A replay after a success adds nothing: the inbox row may already be applied and deleted, but the
            // terminal status still tells that it was recorded.
            if (!outbox.hasRecordedCarrierOptOut(sid)) {
                recordCarrierOptOut(sid);
            }
        }
        StatusUpdate update = outbox.recordDeliveryStatus(sid, status, errorCode, clock.instant(), deliveredAt);
        // 21610 is an opt-out, not a delivery failure: the patient chose it, and there is nothing to repair.
        if (update.applied() && status.isFailure() && !carrierOptOut) {
            String alertCode = errorCode != null ? "TWILIO_" + errorCode : "TWILIO_" + status.name();
            log.error("NOTIFICATION_DELIVERY_FAILED outboxId={} offerId={} clinicId={} channel=SMS deliveryStatus={}"
                    + " errorCode={}", update.outboxId(), update.offerId(), update.clinicId(), status.name(), alertCode);
            alerts.recordFailure(Channel.SMS, alertCode);
        }
        return update;
    }

    static final String CARRIER_OPT_OUT = "21610";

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
        try {
            optOuts.recordSms(InboundOptOut.Type.CARRIER_21610, recipient.get().phone(), recipient.get().waitlistEntryId(),
                    OptOutDeadline.start(STATUS_OPT_OUT_BUDGET));
        } catch (RuntimeException e) {
            log.error("{} entry {}: {}", OpsAlertService.CARRIER_OPT_OUT_NOT_RECORDED,
                    recipient.get().waitlistEntryId(), OptOutNotRecordedException.typeOf(e));
            alerts.recordFailure(Channel.SMS, OpsAlertService.CARRIER_OPT_OUT_NOT_RECORDED);
            throw e;
        }
    }

    /** Keeps the whole treatment of a 21610 status under 10 seconds, opt-out included. */
    static final java.time.Duration STATUS_OPT_OUT_BUDGET = java.time.Duration.ofSeconds(6);
}
