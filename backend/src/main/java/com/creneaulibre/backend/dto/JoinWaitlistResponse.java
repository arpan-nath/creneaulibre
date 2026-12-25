package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.domain.WaitlistStatus;

/** Réponse publique : aucune donnée personnelle du patient. */
public record JoinWaitlistResponse(
        Long id, String clinicName, String serviceName, NotifyChannel notifyChannel, WaitlistStatus status) {

    public static JoinWaitlistResponse from(WaitlistEntry entry) {
        return new JoinWaitlistResponse(entry.getId(), entry.getClinic().getName(), entry.getService().getName(),
                entry.getNotifyChannel(), entry.getStatus());
    }
}
