package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.ChannelConsentStatus;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.ContactNormalizer;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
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

    public void send(OfferNotification notification) {
        // The transaction ends before the call to the provider, which may be slow.
        if (!Boolean.TRUE.equals(freshRead.execute(status -> isAllowed(notification)))) {
            log.warn("Message not sent, without consent, after an opt-out or to an invalid contact: entry {}, channel {}",
                    notification.waitlistEntryId(), notification.channel());
            return;
        }
        if (notification.channel() == OfferNotification.Channel.SMS) {
            // Before the provider: a patient may reply STOP as soon as the message arrives.
            try {
                optOuts.recordSmsDispatch(notification.waitlistEntryId());
            } catch (RuntimeException e) {
                log.error("SMS not sent, its dispatch could not be recorded: entry {}, {}",
                        notification.waitlistEntryId(), e.getClass().getSimpleName());
                return;
            }
        }
        provider.send(notification);
    }

    private boolean isAllowed(OfferNotification notification) {
        ContactChannel channel = notification.channel().contact();
        // An invalid contact cannot be compared with the opt-outs.
        return notification.waitlistEntryId() != null
                && ContactNormalizer.normalize(channel, notification.recipient()) != null
                && entries.findById(notification.waitlistEntryId())
                        .filter(entry -> entry.consentStatus(channel) == ChannelConsentStatus.OK)
                        .filter(entry -> isContactOf(entry, channel, notification.recipient()))
                        .filter(entry -> !optOuts.isOptedOut(
                                channel, entry.getClinic().getId(), notification.recipient()))
                        .isPresent();
    }

    /** The consent only covers the contact for which it was given. */
    private static boolean isContactOf(WaitlistEntry entry, ContactChannel channel, String recipient) {
        return entry.contact(channel).equals(recipient);
    }
}
