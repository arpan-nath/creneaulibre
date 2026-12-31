package com.creneaulibre.backend.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Development and tests: sends nothing, but logs the link so that it can be opened. Never logs the recipient. */
class LogNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(LogNotificationSender.class);

    @Override
    public void send(OfferNotification notification) {
        log.info("Notification {} (entry {}): {}",
                notification.channel(), notification.waitlistEntryId(), notification.claimUrl());
    }
}
