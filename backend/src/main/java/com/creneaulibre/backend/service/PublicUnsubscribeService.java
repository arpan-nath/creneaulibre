package com.creneaulibre.backend.service;

import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.consent.InboundOptOuts.PendingUnsubscription;
import com.creneaulibre.backend.consent.OptOutDeadline;
import com.creneaulibre.backend.consent.OptOutNotRecordedException;
import com.creneaulibre.backend.consent.UnsubscriptionNotConfirmedException;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.dto.UnsubscribeResponse;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.notification.OpsAlertService;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Unsubscription from the link of an email; its token identifies the patient. */
@Service
public class PublicUnsubscribeService {

    private static final Logger log = LoggerFactory.getLogger(PublicUnsubscribeService.class);

    private final WaitlistEntryRepository entries;
    private final InboundOptOuts optOuts;
    private final OpsAlertService alerts;

    public PublicUnsubscribeService(WaitlistEntryRepository entries, InboundOptOuts optOuts, OpsAlertService alerts) {
        this.entries = entries;
        this.optOuts = optOuts;
        this.alerts = alerts;
    }

    /**
     * Changes nothing: mail software opens the links by itself.
     *
     * @throws UnsubscriptionNotConfirmedException if the patient unsubscribed, but it cannot be applied yet
     */
    public UnsubscribeResponse get(String token) {
        WaitlistEntry entry = find(token);
        // First the inbox, then the entry again: in the other order, an unsubscription applied in between would be missed.
        PendingUnsubscription pending = pendingOf(entry);
        boolean applied = find(token).getEmailUnsubscribedAt() != null;
        if (pending == PendingUnsubscription.BLOCKED && !applied) {
            throw new UnsubscriptionNotConfirmedException();
        }
        return new UnsubscribeResponse(
                entry.getClinic().getName(), applied || pending == PendingUnsubscription.RECEIVED);
    }

    /**
     * Unsubscribes the email of the entry from its clinic, and no other. Can be repeated. Only recorded here: it blocks the
     * emails at once, and OptOutInboxJob applies it to the entries.
     *
     * <p>A failure is reported like the one of a STOP: nothing proves that the mail software that calls the link by itself
     * tries again, and the patient could still receive emails.
     *
     * @throws UnsubscriptionNotConfirmedException if it is recorded, but cannot be applied yet: the page shows any success
     *     as done
     */
    public UnsubscribeResponse unsubscribe(String token) {
        OptOutDeadline deadline = OptOutDeadline.start();
        WaitlistEntry entry = record(token, deadline);
        // Once it is committed, whatever happens here: a failure is not one of the recording, and has no alert of its own.
        // The request that is in the way has one (OPT_OUT_NOT_APPLIED).
        if (entry.getEmailUnsubscribedAt() == null
                && optOuts.within(deadline, () -> pendingOf(entry)) == PendingUnsubscription.BLOCKED) {
            throw new UnsubscriptionNotConfirmedException();
        }
        return new UnsubscribeResponse(entry.getClinic().getName(), true);
    }

    private PendingUnsubscription pendingOf(WaitlistEntry entry) {
        return optOuts.pendingUnsubscription(entry.getId(), entry.getClinic().getId(), entry.getPatientEmail());
    }

    private WaitlistEntry record(String token, OptOutDeadline deadline) {
        try {
            WaitlistEntry entry = optOuts.within(deadline, () -> find(token));
            optOuts.recordUnsubscription(
                    entry.getId(), entry.getClinic().getId(), entry.getPatientEmail(), deadline);
            return entry;
        } catch (ApiException e) {
            // Unknown token: there is nothing to record.
            throw e;
        } catch (RuntimeException e) {
            // Neither the token, the email nor the message of the exception, which could quote them.
            log.error("{} {}", OpsAlertService.UNSUBSCRIBE_NOT_RECORDED, OptOutNotRecordedException.typeOf(e));
            alerts.recordFailure(Channel.EMAIL, OpsAlertService.UNSUBSCRIBE_NOT_RECORDED);
            throw e;
        }
    }

    private WaitlistEntry find(String token) {
        return entries.findByUnsubscribeToken(token)
                .orElseThrow(() -> ApiException.notFound("Lien de désinscription introuvable."));
    }
}
