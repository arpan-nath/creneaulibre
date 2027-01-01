package com.creneaulibre.backend.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class WaitlistEntryConsentTest {

    private static final Instant NOW = Instant.parse("2027-01-15T12:00:00Z");

    @ParameterizedTest
    @CsvSource({
            ",      false, false, NOT_PROVIDED",
            "'  ',  true,  true,  NOT_PROVIDED",
            "x,     false, false, NO_CONSENT",
            "x,     true,  false, OK",
            "x,     true,  true,  OPTED_OUT",
            "x,     false, true,  OPTED_OUT"})
    void derivesTheStatusOfEachChannel(String contact, boolean consent, boolean optedOut,
            ChannelConsentStatus expected) {
        for (ContactChannel channel : ContactChannel.values()) {
            WaitlistEntry entry = entry(channel == ContactChannel.EMAIL ? contact : "other",
                    channel == ContactChannel.SMS ? contact : "other", NotifyChannel.BOTH);
            if (consent) {
                consent(entry, channel);
            }
            if (optedOut) {
                entry.optOut(channel, NOW);
            }

            assertThat(entry.consentStatus(channel)).isEqualTo(expected);
            assertThat(entry.consentStatus(other(channel))).isEqualTo(ChannelConsentStatus.NO_CONSENT);
        }
    }

    @ParameterizedTest
    @CsvSource({
            "BOTH,  true,  true,  BOTH",
            "BOTH,  true,  false, EMAIL",
            "BOTH,  false, true,  SMS",
            "BOTH,  false, false, ",
            "EMAIL, true,  true,  EMAIL",
            "EMAIL, false, true,  ",
            "SMS,   true,  true,  SMS",
            "SMS,   true,  false, "})
    void isNotifiableOnlyOnTheChosenChannelsWithConsent(NotifyChannel chosen, boolean email, boolean sms,
            NotifyChannel expected) {
        WaitlistEntry entry = entry("a@b.ca", "+15145550199", chosen);
        if (email) {
            consent(entry, ContactChannel.EMAIL);
        }
        if (sms) {
            consent(entry, ContactChannel.SMS);
        }

        assertThat(entry.notifiableChannel()).isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource(ContactChannel.class)
    void anOptOutKeepsItsFirstDateAndSurvivesANewConsent(ContactChannel channel) {
        WaitlistEntry entry = entry("a@b.ca", "+15145550199", NotifyChannel.BOTH);
        entry.optOut(channel, NOW);
        entry.optOut(channel, NOW.plusSeconds(60));
        consent(entry, channel);

        assertThat(channel == ContactChannel.SMS ? entry.getSmsOptedOutAt() : entry.getEmailUnsubscribedAt())
                .isEqualTo(NOW);
        assertThat(entry.consentStatus(channel)).isEqualTo(ChannelConsentStatus.OPTED_OUT);
    }

    @Test
    void optingInBySmsNeitherCreatesAConsentNorTouchesTheEmail() {
        WaitlistEntry entry = entry("a@b.ca", "+15145550199", NotifyChannel.BOTH);
        entry.optOut(ContactChannel.SMS, NOW);
        entry.optOut(ContactChannel.EMAIL, NOW);

        entry.clearSmsOptOut();

        assertThat(entry.consentStatus(ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.NO_CONSENT);
        assertThat(entry.consentStatus(ContactChannel.EMAIL)).isEqualTo(ChannelConsentStatus.OPTED_OUT);
    }

    private static ContactChannel other(ContactChannel channel) {
        return channel == ContactChannel.SMS ? ContactChannel.EMAIL : ContactChannel.SMS;
    }

    private static void consent(WaitlistEntry entry, ContactChannel channel) {
        entry.recordConsent(channel, ConsentSource.PATIENT_FORM, ConsentTexts.CURRENT_VERSION, null, NOW);
    }

    private static WaitlistEntry entry(String email, String phone, NotifyChannel channel) {
        return new WaitlistEntry(null, null, "Marie", email, phone, channel, NOW, "token");
    }
}
