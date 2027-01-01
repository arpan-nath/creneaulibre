package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.config.StackTraces;
import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.ContactNormalizer;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Single way to the providers: every message goes through here, right before it is sent. The consent is read again from
 * the database, since it may have been withdrawn after the message was built. When in doubt, nothing is sent.
 *
 * <p>An opt-out is first received, without waiting for anything, then applied to the entries. Both are checked:
 * <ul>
 * <li>what is applied cannot change from the check until the provider has answered (see
 * {@link ContactOptOuts#withoutConcurrentOptOut});
 * <li>what is only received is read under the same lock, and once more as the last thing before the call. An opt-out
 * received after that instant crosses the message, as if the patient had replied during the call.
 * </ul>
 * A claim does not wait either: the offer is only read again right before the call.
 *
 * <p>Deliberately not a {@link NotificationSender}, so that neither can be injected instead of the other.
 */
@Component
public class ConsentGatedNotificationSender {

    private static final Logger log = LoggerFactory.getLogger(ConsentGatedNotificationSender.class);

    private static final String INVALID_CONTACT = "INVALID_CONTACT";
    private static final String OPTED_OUT = "OPTED_OUT";
    /** The patient replied STOP, but not to this clinic: it must not learn it, not even from a code. */
    private static final String SMS_UNAVAILABLE = "SMS_UNAVAILABLE";

    private final NotificationSender provider;
    private final WaitlistEntryRepository entries;
    private final ContactOptOuts optOuts;
    private final TransactionTemplate freshRead;

    ConsentGatedNotificationSender(NotificationSender provider, WaitlistEntryRepository entries,
            ContactOptOuts optOuts, PlatformTransactionManager transactionManager) {
        this.provider = provider;
        this.entries = entries;
        this.optOuts = optOuts;
        // Always a new one: its persistence context holds no entity read earlier.
        this.freshRead = new TransactionTemplate(transactionManager);
        this.freshRead.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.freshRead.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.freshRead.setReadOnly(true);
    }

    /**
     * To be called for each attempt, not only the first one.
     *
     * @param offerRefusal why the offer is no longer worth announcing, as a code; empty if it still is. Called after the
     *     check of the consent and right before the call to the provider, in a transaction that must lock nothing: another
     *     message to the same contact may have been long, and a claim committed meanwhile
     */
    public DeliveryResult send(OfferNotification notification, Supplier<Optional<String>> offerRefusal) {
        if (isInvalid(notification)) {
            return refused(notification, INVALID_CONTACT);
        }
        Long dispatch = null;
        if (notification.channel() == OfferNotification.Channel.SMS) {
            try {
                dispatch = optOuts.reserveSmsDispatch(notification.waitlistEntryId());
            } catch (RuntimeException e) {
                return dispatchNotRecorded(notification, e);
            }
        }
        Attempt attempt = new Attempt(notification, dispatch, offerRefusal);
        DeliveryResult result;
        try {
            result = optOuts.withoutConcurrentOptOut(notification.channel().contact(), notification.waitlistEntryId(),
                    notification.recipient(), attempt::run);
        } catch (RuntimeException e) {
            if (attempt.handedOver) {
                // Unexpected from a provider: the message may have left, so its dispatch stays.
                throw e;
            }
            result = attempt.checked && dispatch != null
                    ? dispatchNotRecorded(notification, e) : consentNotRead(notification, e);
        }
        if (!attempt.handedOver && dispatch != null) {
            undoDispatch(dispatch, notification);
        }
        // The lock is released: recording an opt-out needs a connection, for which nobody else may wait.
        attempt.afterRelease.forEach(Runnable::run);
        return result;
    }

    /** What happens while the opt-outs of the contact wait, and how far it went. */
    private final class Attempt {

        private final OfferNotification notification;
        private final Long dispatch;
        private final Supplier<Optional<String>> offerRefusal;
        private final List<Runnable> afterRelease = new ArrayList<>();
        private boolean checked;
        private boolean handedOver;

        /** @param dispatch reserved for an SMS; null for an email, or if the entry does not exist */
        private Attempt(OfferNotification notification, Long dispatch, Supplier<Optional<String>> offerRefusal) {
            this.notification = notification;
            this.dispatch = dispatch;
            this.offerRefusal = offerRefusal;
        }

        private DeliveryResult run() {
            Optional<String> refusal = refusal(notification);
            if (refusal.isPresent()) {
                return refused(notification, refusal.get());
            }
            // After the consent: what became of the offer does not concern a patient who opted out.
            Optional<String> useless = offerRefusal.get();
            if (useless.isPresent()) {
                return DeliveryResult.refused(useless.get());
            }
            checked = true;
            if (notification.channel() == OfferNotification.Channel.SMS) {
                optOuts.recordSmsDispatch(dispatch);
            }
            // Again, as the last thing before the call: an opt-out is received without waiting for the lock.
            if (pendingRefusal(notification).isPresent()) {
                if (dispatch != null) {
                    // Still under the lock, and before the code is chosen: this SMS, which does not leave, must not be
                    // the one that the STOP answers.
                    undoDispatch(dispatch, notification);
                }
                return refused(notification, pendingRefusal(notification).orElse(SMS_UNAVAILABLE));
            }
            handedOver = true;
            DeliveryResult result = provider.send(notification, afterRelease::add);
            if (dispatch != null) {
                settle(dispatch, notification, result);
            }
            return result;
        }
    }

    private static DeliveryResult refused(OfferNotification notification, String code) {
        log.warn("Message not sent, without consent, after an opt-out or to an invalid contact: entry {}, channel {}, {}",
                notification.waitlistEntryId(), notification.channel(), code);
        return DeliveryResult.refused(code);
    }

    private static DeliveryResult dispatchNotRecorded(OfferNotification notification, RuntimeException e) {
        log.error("SMS not sent, its dispatch could not be recorded: entry {}, {}",
                notification.waitlistEntryId(), e.getClass().getSimpleName());
        return DeliveryResult.retryable("SMS_DISPATCH_NOT_RECORDED");
    }

    private static DeliveryResult consentNotRead(OfferNotification notification, RuntimeException e) {
        log.error("Échec d'envoi {}, consent not read: entry {}{}", notification.channel(),
                notification.waitlistEntryId(), StackTraces.withoutMessages(e));
        return DeliveryResult.retryable("CONSENT_NOT_READ");
    }

    /**
     * Whether the patient could still be sent this message, without sending it nor excluding a concurrent opt-out.
     *
     * @return why not, as a code; empty if they could
     */
    Optional<String> refusalOf(OfferNotification notification) {
        return isInvalid(notification)
                ? Optional.of(INVALID_CONTACT) : freshRead.execute(status -> refusal(notification));
    }

    /** Whether the provider of this channel can be given a message again without the patient receiving it twice. */
    boolean deduplicatesRetries(OfferNotification.Channel channel) {
        return provider.deduplicatesRetries(channel);
    }

    /**
     * The dispatch tells which clinic a STOP answers. It is recorded before the call, so that a restart during the call
     * does not lose it. It is then removed if the SMS certainly did not leave. If nobody knows (ambiguous answer, or
     * exception), it stays. Before the lock is released: a STOP that waited for it reads the right dispatches.
     */
    private void settle(long dispatch, OfferNotification notification, DeliveryResult result) {
        switch (result.outcome()) {
            case SENT, AMBIGUOUS -> forgetEarlierDispatches(dispatch, notification);
            case RETRYABLE, PERMANENT, REFUSED -> undoDispatch(dispatch, notification);
        }
    }

    private void undoDispatch(long dispatch, OfferNotification notification) {
        try {
            optOuts.undoSmsDispatch(dispatch);
        } catch (RuntimeException e) {
            // The result of the sending matters more. Until the next SMS, a STOP could be attributed to this clinic.
            log.error("SMS not sent, but its dispatch could not be undone: entry {}, {}",
                    notification.waitlistEntryId(), e.getClass().getSimpleName());
        }
    }

    private void forgetEarlierDispatches(long dispatch, OfferNotification notification) {
        try {
            optOuts.forgetEarlierSmsDispatches(notification.waitlistEntryId(), dispatch);
        } catch (RuntimeException e) {
            // Harmless: a STOP answers the last one, and the next SMS that leaves forgets them all.
            log.warn("Earlier SMS dispatches not deleted: entry {}, {}",
                    notification.waitlistEntryId(), e.getClass().getSimpleName());
        }
    }

    /** An invalid contact cannot be compared with the opt-outs. */
    private static boolean isInvalid(OfferNotification notification) {
        return notification.waitlistEntryId() == null || ContactNormalizer.normalize(
                notification.channel().contact(), notification.recipient()) == null;
    }

    /** @return why the message must not be sent, as a code; empty if it may be */
    private Optional<String> refusal(OfferNotification notification) {
        ContactChannel channel = notification.channel().contact();
        WaitlistEntry entry = entries.findById(notification.waitlistEntryId()).orElse(null);
        if (entry == null) {
            return Optional.of(INVALID_CONTACT);
        }
        return switch (entry.consentStatus(channel)) {
            case NOT_PROVIDED -> Optional.of(INVALID_CONTACT);
            case NO_CONSENT -> Optional.of("CONSENT_MISSING");
            case OPTED_OUT -> Optional.of(OPTED_OUT);
            case UNAVAILABLE -> Optional.of(SMS_UNAVAILABLE);
            case OK -> {
                if (!isContactOf(entry, channel, notification.recipient())) {
                    yield Optional.of("CONSENT_MISSING");
                }
                Long clinicId = entry.getClinic().getId();
                if (!optOuts.isOptedOut(channel, clinicId, notification.recipient())) {
                    yield pendingRefusal(notification);
                }
                // Through another entry, maybe of another clinic.
                yield Optional.of(optOuts.isOptedOutInClinic(channel, clinicId, notification.recipient())
                        ? OPTED_OUT : SMS_UNAVAILABLE);
            }
        };
    }

    /** Because of an opt-out received and not applied yet. To be called in a transaction. */
    private Optional<String> pendingRefusal(OfferNotification notification) {
        Long clinicId = entries.findClinicId(notification.waitlistEntryId()).orElse(null);
        return switch (optOuts.pendingStatus(
                notification.channel().contact(), clinicId, notification.recipient())) {
            case OPTED_OUT -> Optional.of(OPTED_OUT);
            case UNAVAILABLE -> Optional.of(SMS_UNAVAILABLE);
            case OK, NO_CONSENT, NOT_PROVIDED -> Optional.empty();
        };
    }

    /** The consent only covers the contact for which it was given. */
    private static boolean isContactOf(WaitlistEntry entry, ContactChannel channel, String recipient) {
        return entry.contact(channel).equals(recipient);
    }
}
