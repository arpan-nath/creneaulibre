package com.creneaulibre.backend.service;

import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.consent.OptOutDeadline;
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
    private final ContactOptOuts optOuts;
    private final OpsAlertService alerts;

    public PublicUnsubscribeService(WaitlistEntryRepository entries, ContactOptOuts optOuts, OpsAlertService alerts) {
        this.entries = entries;
        this.optOuts = optOuts;
        this.alerts = alerts;
    }

    /** Changes nothing: mail software opens the links by itself. */
    public UnsubscribeResponse get(String token) {
        WaitlistEntry entry = find(token);
        return new UnsubscribeResponse(entry.getClinic().getName(), entry.getEmailUnsubscribedAt() != null);
    }

    /**
     * Unsubscribes the email of the entry from its clinic, and no other: see {@link ContactOptOuts}. Can be repeated.
     *
     * <p>A failure is reported like the one of a STOP: nothing proves that the mail software that calls the link by itself
     * tries again, and the patient could still receive emails.
     */
    public UnsubscribeResponse unsubscribe(String token) {
        OptOutDeadline deadline = OptOutDeadline.start();
        try {
            WaitlistEntry entry = optOuts.retriedWithoutConnection(deadline, () -> find(token));
            optOuts.unsubscribeEmailOf(entry.getId(), entry.getClinic().getId(), entry.getPatientEmail(), deadline);
            return new UnsubscribeResponse(entry.getClinic().getName(), true);
        } catch (ApiException e) {
            // Unknown token: there is nothing to record.
            throw e;
        } catch (RuntimeException e) {
            // Neither the token, the email nor the message of the exception, which could quote them.
            log.error("{} {}", OpsAlertService.UNSUBSCRIBE_NOT_RECORDED, e.getClass().getSimpleName());
            alerts.recordFailure(Channel.EMAIL, OpsAlertService.UNSUBSCRIBE_NOT_RECORDED);
            throw e;
        }
    }

    private WaitlistEntry find(String token) {
        return entries.findByUnsubscribeToken(token)
                .orElseThrow(() -> ApiException.notFound("Lien de désinscription introuvable."));
    }
}
