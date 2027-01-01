package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.config.StackTraces;
import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.ContactNormalizer;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.util.Optional;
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

    /** To be called for each attempt, not only the first one. */
    public DeliveryResult send(OfferNotification notification) {
        // The transaction ends before the call to the provider, which may be slow.
        Optional<String> refusal;
        try {
            refusal = freshRead.execute(status -> refusal(notification));
        } catch (RuntimeException e) {
            log.error("Échec d'envoi {}, consent not read: entry {}{}", notification.channel(),
                    notification.waitlistEntryId(), StackTraces.withoutMessages(e));
            return DeliveryResult.retryable("CONSENT_NOT_READ");
        }
        if (refusal.isPresent()) {
            log.warn("Message not sent, without consent, after an opt-out or to an invalid contact: entry {}, channel {}, "
                    + "{}", notification.waitlistEntryId(), notification.channel(), refusal.get());
            return DeliveryResult.refused(refusal.get());
        }
        return notification.channel() == OfferNotification.Channel.SMS
                ? sendSms(notification) : provider.send(notification);
    }

    /** Whether the provider of this channel can be given a message again without the patient receiving it twice. */
    boolean deduplicatesRetries(OfferNotification.Channel channel) {
        return provider.deduplicatesRetries(channel);
    }

    /**
     * The dispatch tells which clinic a STOP answers. It is recorded before the call: a patient may reply as soon as the
     * message arrives, before the provider has answered, and a restart during the call must not lose it. It is then
     * removed if the SMS certainly did not leave. If nobody knows (ambiguous answer, or exception), it stays.
     */
    private DeliveryResult sendSms(OfferNotification notification) {
        long dispatch;
        try {
            dispatch = optOuts.recordSmsDispatch(notification.waitlistEntryId());
        } catch (RuntimeException e) {
            log.error("SMS not sent, its dispatch could not be recorded: entry {}, {}",
                    notification.waitlistEntryId(), e.getClass().getSimpleName());
            return DeliveryResult.retryable("SMS_DISPATCH_NOT_RECORDED");
        }
        DeliveryResult result = provider.send(notification);
        switch (result.outcome()) {
            case SENT, AMBIGUOUS -> { }
            case RETRYABLE, PERMANENT, REFUSED -> undoDispatch(dispatch, notification);
        }
        return result;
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

    /** @return why the message must not be sent, as a code; empty if it may be */
    private Optional<String> refusal(OfferNotification notification) {
        ContactChannel channel = notification.channel().contact();
        // An invalid contact cannot be compared with the opt-outs.
        if (notification.waitlistEntryId() == null
                || ContactNormalizer.normalize(channel, notification.recipient()) == null) {
            return Optional.of(INVALID_CONTACT);
        }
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
                yield optOuts.isOptedOut(channel, entry.getClinic().getId(), notification.recipient())
                        ? Optional.of(OPTED_OUT) : Optional.empty();
            }
        };
    }

    /** The consent only covers the contact for which it was given. */
    private static boolean isContactOf(WaitlistEntry entry, ContactChannel channel, String recipient) {
        return entry.contact(channel).equals(recipient);
    }
}
