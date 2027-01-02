package com.creneaulibre.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.creneaulibre.backend.FixedClockConfig;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.Service;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.notification.OpsAlertService;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.QueryTimeoutException;

@ExtendWith(OutputCaptureExtension.class)
class PublicUnsubscribeServiceTest {

    private static final String EMAIL = "marie@example.com";

    private final WaitlistEntryRepository entries = mock(WaitlistEntryRepository.class);
    private final InboundOptOuts inbox = mock(InboundOptOuts.class);
    private final OpsAlertService alerts = mock(OpsAlertService.class);

    /** The patient is told that nothing is certain, but nobody is told that the unsubscription is lost: it is recorded. */
    @Test
    void aFailureAfterTheRecordingIsNotReportedAsALostUnsubscription(CapturedOutput output) {
        Clinic clinic = new Clinic("Clinique Rosemont", "rosemont", "admin@rosemont.ca");
        WaitlistEntry marie = TestData.consentingEntry(clinic, new Service(clinic, "Nettoyage", 30), "Marie", EMAIL,
                "+15145550101", NotifyChannel.BOTH, FixedClockConfig.NOW);
        when(entries.findByUnsubscribeToken("token")).thenReturn(Optional.of(marie));
        when(inbox.within(any(), any())).thenAnswer(call -> call.<Supplier<?>>getArgument(1).get());
        QueryTimeoutException failure = new QueryTimeoutException("busy");
        when(inbox.pendingUnsubscription(any(), any(), any())).thenThrow(failure);

        assertThatThrownBy(() -> new PublicUnsubscribeService(entries, inbox, mock(ContactOptOuts.class), alerts).unsubscribe("token"))
                .isSameAs(failure);

        var order = inOrder(inbox);
        order.verify(inbox).recordUnsubscription(any(), any(), any(), any());
        order.verify(inbox).pendingUnsubscription(any(), any(), any());
        verifyNoInteractions(alerts);
        assertThat(output).doesNotContain("UNSUBSCRIBE_NOT_RECORDED");
    }
}
