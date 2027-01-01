package com.creneaulibre.backend.notification;

import com.creneaulibre.backend.config.FatalErrorShutdown;
import com.creneaulibre.backend.config.StackTraces;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
class OfferNotificationListener {

    private static final Logger log = LoggerFactory.getLogger(OfferNotificationListener.class);

    private final NotificationDispatcher dispatcher;
    private final TaskExecutor executor;
    private final FatalErrorShutdown fatalErrors;

    OfferNotificationListener(NotificationDispatcher dispatcher,
            @Qualifier("notificationExecutor") TaskExecutor executor, FatalErrorShutdown fatalErrors) {
        this.dispatcher = dispatcher;
        this.executor = executor;
        this.fatalErrors = fatalErrors;
    }

    /**
     * Jamais appelé en cas de rollback. À ce stade la connexion à la base n'est pas encore rendue et la réponse HTTP
     * attend : l'envoi, potentiellement lent, est donc confié à un autre fil.
     *
     * <p>Only a first attempt, made at once: the outbox already holds the messages, and {@link NotificationRetryJob} sends
     * the ones that are still there.
     *
     * <p>An Exception is logged and does not stop the other notifications. An Error shuts the application down. In a
     * thread of the executor, UncaughtErrorConfig does it. Here, it has to be done before throwing the Error again, since
     * Spring stops it after the commit: it only logs it (FrameworkExceptionFilter). The next ones are not submitted.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onOffersCreated(OffersCreatedEvent event) {
        for (QueuedNotification notification : event.notifications()) {
            try {
                submit(notification);
            } catch (Error e) {
                fatalErrors.shutDown("Notification " + notification.channel() + " not submitted", e);
                throw e;
            }
        }
    }

    /**
     * Also used by {@link NotificationRetryJob}. Whatever fails here, the message stays in the outbox, and the next run
     * of the job submits it.
     *
     * @return false if the executor refused it
     */
    boolean submit(QueuedNotification notification) {
        try {
            executor.execute(() -> send(notification));
            return true;
        } catch (TaskRejectedException e) {
            // Sans la pile : une file pleine peut provoquer des centaines de rejets d'affilée.
            log.error("Envoi {} rejeté : file des notifications pleine ou arrêt en cours", notification.channel());
        } catch (Exception e) {
            log.error("Envoi {} abandonné{}", notification.channel(), StackTraces.withoutMessages(e));
        }
        return false;
    }

    /** Free places in the queue of the executor; other threads may take some of them meanwhile. */
    int remainingCapacity() {
        return executor instanceof ThreadPoolTaskExecutor pool
                ? pool.getThreadPoolExecutor().getQueue().remainingCapacity()
                // Without a queue, as in the tests.
                : Integer.MAX_VALUE;
    }

    private void send(QueuedNotification notification) {
        try {
            dispatcher.dispatch(notification.outboxId());
        } catch (Exception e) {
            // For example the database. The message of the exception could quote the patient.
            log.error("Échec d'envoi {}{}", notification.channel(), StackTraces.withoutMessages(e));
        }
    }
}
