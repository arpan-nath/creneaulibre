package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.config.StackTraces;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
class OfferNotificationListener {

    private static final Logger log = LoggerFactory.getLogger(OfferNotificationListener.class);

    private final NotificationSender sender;
    private final TaskExecutor executor;

    OfferNotificationListener(NotificationSender sender,
            @Qualifier("notificationExecutor") TaskExecutor executor) {
        this.sender = sender;
        this.executor = executor;
    }

    /**
     * Jamais appelé en cas de rollback. À ce stade la connexion à la base n'est pas encore rendue et la réponse HTTP
     * attend : l'envoi, potentiellement lent, est donc confié à un autre fil.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onOffersCreated(OffersCreatedEvent event) {
        for (OfferNotification notification : event.notifications()) {
            try {
                executor.execute(() -> send(notification));
            } catch (TaskRejectedException e) {
                // Sans la pile : une file pleine peut provoquer des centaines de rejets d'affilée.
                log.error("Envoi {} rejeté : file des notifications pleine ou arrêt en cours", notification.channel());
            } catch (Throwable e) {
                // Errors included: Spring would log them with their message, and the next notifications would be lost.
                log.error("Envoi {} abandonné{}", notification.channel(), StackTraces.withoutMessages(e));
            }
        }
    }

    private void send(OfferNotification notification) {
        try {
            sender.send(notification);
        } catch (Throwable e) {
            // Errors included, and not thrown again: the JVM would print them with their message on the error stream.
            log.error("Échec d'envoi {}{}", notification.channel(), StackTraces.withoutMessages(e));
        }
    }
}
