package com.creneaulibre.backend.service;

import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.ChannelConsentStatus;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.notification.NotificationOutbox;
import com.creneaulibre.backend.notification.OfferNotification;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.notification.OffersCreatedEvent;
import com.creneaulibre.backend.notification.QueuedNotification;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Offers a slot to patients, in the same way after a cancellation and for the waves that follow it. */
@Component
class OfferCreator {

    /** Order in which the waiting patients are served. */
    static final Comparator<WaitlistEntry> FIFO =
            Comparator.comparing(WaitlistEntry::getCreatedAt).thenComparing(WaitlistEntry::getId);

    private static final Logger log = LoggerFactory.getLogger(OfferCreator.class);

    private final SlotOfferRepository offers;
    private final NotificationOutbox outbox;
    private final ApplicationEventPublisher events;
    private final ContactOptOuts optOuts;
    private final Clock clock;

    OfferCreator(SlotOfferRepository offers, NotificationOutbox outbox, ApplicationEventPublisher events,
            ContactOptOuts optOuts, Clock clock) {
        this.offers = offers;
        this.outbox = outbox;
        this.events = events;
        this.optOuts = optOuts;
        this.clock = clock;
    }

    /**
     * Creates one PENDING offer per entry, which becomes NOTIFIED. The slot and the entries must be locked. The messages
     * to send are stored in the same transaction: an offer never exists without them.
     *
     * @param now truncated to the second, like the columns of the offers; the outbox row keeps the microsecond
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void offer(Slot slot, List<WaitlistEntry> lockedEntries, Instant now) {
        Clinic clinic = slot.getClinic();
        List<QueuedNotification> notifications = new ArrayList<>();
        Map<Long, ChannelConsentStatus> sms = optOuts.smsStatuses(lockedEntries);
        for (WaitlistEntry entry : lockedEntries) {
            SlotOffer offer = offers.save(new SlotOffer(slot, entry, RandomTokens.next(), OfferStatus.PENDING,
                    now.plus(SlotService.OFFER_VALIDITY), now));
            entry.markNotified();
            if (clinic.isDemo()) {
                // Anyone can open a demo and enter any contact details: no message is even stored.
                log.info("Demo clinic {}: skipping external notification for offer {}", clinic.getId(), offer.getId());
                continue;
            }
            List<Channel> channels = OfferNotification.channelsFor(entry).stream()
                    .filter(channel -> channel != Channel.SMS || sms.get(entry.getId()) == ChannelConsentStatus.OK)
                    .toList();
            if (channels.isEmpty()) {
                log.warn("Offre {} : aucune coordonnée pour le canal {}", offer.getId(), entry.getNotifyChannel());
            }
            channels.forEach(channel -> notifications.add(outbox.add(offer, channel, clock.instant())));
        }
        // Les envois n'ont lieu qu'après le commit (voir OfferNotificationListener).
        events.publishEvent(new OffersCreatedEvent(notifications));
    }
}
