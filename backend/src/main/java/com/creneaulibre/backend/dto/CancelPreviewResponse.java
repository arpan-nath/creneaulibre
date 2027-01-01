package com.creneaulibre.backend.dto;

import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.domain.ChannelConsentStatus;
import java.util.List;
import java.util.Map;

/**
 * Who would be notified if the slot was cancelled now.
 *
 * @param waveSize size of the waves that may follow the cancellation, which itself is not limited
 * @param recipients all the eligible patients, in the order in which they are served
 */
public record CancelPreviewResponse(Long slotId, Long serviceId, String serviceName, int waveSize, int totalEligible,
        List<Recipient> recipients) {

    /**
     * Deliberately without the contact details of the patient.
     *
     * @param channel where the patient would really be notified: only one channel of BOTH may have a consent
     */
    public record Recipient(Long waitlistEntryId, String patientName, NotifyChannel channel) {
    }

    public static CancelPreviewResponse from(Slot slot, int waveSize, List<WaitlistEntry> eligible,
            Map<Long, ChannelConsentStatus> smsStatuses) {
        return new CancelPreviewResponse(slot.getId(), slot.getService().getId(), slot.getService().getName(),
                waveSize, eligible.size(), eligible.stream()
                        .map(entry -> new Recipient(entry.getId(), entry.getPatientName(),
                                entry.notifiableChannel(smsStatuses.get(entry.getId()))))
                        .toList());
    }
}
