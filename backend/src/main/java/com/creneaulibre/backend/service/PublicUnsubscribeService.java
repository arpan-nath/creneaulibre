package com.creneaulibre.backend.service;

import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.dto.UnsubscribeResponse;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import org.springframework.stereotype.Service;

/** Unsubscription from the link of an email; its token identifies the patient. */
@Service
public class PublicUnsubscribeService {

    private final WaitlistEntryRepository entries;
    private final ContactOptOuts optOuts;

    public PublicUnsubscribeService(WaitlistEntryRepository entries, ContactOptOuts optOuts) {
        this.entries = entries;
        this.optOuts = optOuts;
    }

    /** Changes nothing: mail software opens the links by itself. */
    public UnsubscribeResponse get(String token) {
        WaitlistEntry entry = find(token);
        return new UnsubscribeResponse(entry.getClinic().getName(), entry.getEmailUnsubscribedAt() != null);
    }

    /** Unsubscribes the email of the entry from its clinic, and no other: see {@link ContactOptOuts}. Can be repeated. */
    public UnsubscribeResponse unsubscribe(String token) {
        WaitlistEntry entry = find(token);
        optOuts.unsubscribeEmailOf(entry.getId(), entry.getClinic().getId(), entry.getPatientEmail());
        return new UnsubscribeResponse(entry.getClinic().getName(), true);
    }

    private WaitlistEntry find(String token) {
        return entries.findByUnsubscribeToken(token)
                .orElseThrow(() -> ApiException.notFound("Lien de désinscription introuvable."));
    }
}
