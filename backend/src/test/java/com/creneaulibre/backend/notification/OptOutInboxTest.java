package com.creneaulibre.backend.notification;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.MutableClock;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.consent.InboundOptOut;
import com.creneaulibre.backend.consent.InboundOptOut.Type;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.consent.OptOutDeadline;
import com.creneaulibre.backend.consent.OptOutTimeoutException;
import com.creneaulibre.backend.domain.ChannelConsentStatus;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.Service;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** From the inbox of the opt-outs to the waitlist entries: the order, the failures, and what is left of the contacts. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
@Timeout(60)
class OptOutInboxTest {

    private static final String PHONE = "+15145550101";
    private static final String EMAIL = "marie@example.com";
    private static final String OTHER_PHONE = "+15145550102";

    private static final MutableClock CLOCK = new MutableClock(NOW);
    private static final List<OfferNotification> SENT = new CopyOnWriteArrayList<>();

    @TestBean(name = "fixedClock")
    private Clock clock;

    static Clock clock() {
        return CLOCK;
    }

    @TestBean
    private NotificationSender sender;

    static NotificationSender sender() {
        return notification -> {
            SENT.add(notification);
            return DeliveryResult.sent();
        };
    }

    @MockitoSpyBean
    private InboundOptOuts inbox;

    @MockitoSpyBean
    private ContactOptOuts optOuts;

    @MockitoBean
    private OpsAlertService alerts;

    @Autowired
    private OptOutInboxJob job;

    @Autowired
    private ConsentGatedNotificationSender gate;

    @Autowired
    private TestData data;

    @Autowired
    private WaitlistEntryRepository entries;

    @Autowired
    private ClinicRepository clinics;

    @Autowired
    private ServiceRepository services;

    @Autowired
    private JdbcTemplate jdbc;

    private final ExecutorService threads = Executors.newCachedThreadPool();
    private Slot slot;
    private WaitlistEntry marie;

    @BeforeEach
    void createEntry() {
        data.clear();
        CLOCK.set(NOW);
        SENT.clear();
        slot = data.slot(SlotStatus.OPEN);
        marie = entry(PHONE);
    }

    @AfterEach
    void stop() {
        threads.shutdownNow();
        data.clear();
    }

    @Test
    void aRequestOnlyAddsARow() {
        inbox.recordSms(Type.STOP, "(514) 555-0101", null);
        inbox.recordUnsubscription(marie.getId(), clinicId(), " Marie@Example.com ", OptOutDeadline.start());

        assertThat(jdbc.queryForList("SELECT type, contact_key, clinic_id, entry_id, processed_at, claimed_until "
                + "FROM inbound_opt_outs ORDER BY id").stream().<List<Object>>map(row -> new ArrayList<>(row.values())))
                .containsExactly(Arrays.<Object>asList("STOP", PHONE, null, null, null, null),
                        Arrays.<Object>asList("UNSUBSCRIBE", EMAIL, clinicId(), marie.getId(), null, null));
        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.OK);
        assertThat(status(marie, ContactChannel.EMAIL)).isEqualTo(ChannelConsentStatus.OK);
    }

    /** No message can be sent to it, and nothing could be compared with it. */
    @ParameterizedTest
    @CsvSource(value = {"12345", "''", "TWILIO", "NULL"}, nullValues = "NULL")
    void anUnusableNumberIsNotKept(String phone) {
        inbox.recordSms(Type.STOP, phone, null);

        assertThat(rows()).isZero();
    }

    // Deletion and retention

    /** The contact is not needed any more. */
    @Test
    void aRequestIsDeletedAsSoonAsItIsApplied() {
        inbox.recordSms(Type.STOP, PHONE, null);
        inbox.recordUnsubscription(marie.getId(), clinicId(), EMAIL, OptOutDeadline.start());
        // On no list.
        inbox.recordSms(Type.STOP, "+15145559999", null);

        job.applyDue();

        assertThat(jdbc.queryForList("SELECT contact_key FROM inbound_opt_outs")).as("contacts kept").isEmpty();
        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
        assertThat(status(marie, ContactChannel.EMAIL)).isEqualTo(ChannelConsentStatus.OPTED_OUT);
    }

    /** The application stops between the commit and the deletion: applied once only, and purged after 24 hours. */
    @Test
    void whatCouldNotBeDeletedIsPurgedAfterTheRetention(CapturedOutput output) {
        doThrow(new IllegalStateException("stopped")).when(inbox).delete(any());
        inbox.recordSms(Type.STOP, PHONE, null);
        assertThatThrownBy(() -> job.applyDue()).hasMessage("stopped");
        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inbound_opt_outs WHERE processed_at IS NOT NULL",
                Integer.class)).isEqualTo(1);
        // Received since, and never applied: whatever its age, it is not lost.
        inbox.recordSms(Type.STOP, OTHER_PHONE, null);

        CLOCK.advance(Duration.ofHours(24));
        job.purgeProcessed();
        assertThat(rows()).isEqualTo(2);
        CLOCK.advance(Duration.ofSeconds(1));
        job.purgeProcessed();

        assertThat(jdbc.queryForList("SELECT contact_key FROM inbound_opt_outs", String.class))
                .containsExactly(OTHER_PHONE);
        assertThat(output).contains("1 opt-out requests were applied, but had not been deleted").doesNotContain(PHONE);
        verify(optOuts, times(1)).tryApply(any());
    }

    /** What is applied no longer blocks by itself: a START received later must not be hidden by it. */
    @Test
    void aProcessedRequestThatIsStillThereHasNoEffect() {
        doThrow(new IllegalStateException("stopped")).when(inbox).delete(argThat(r -> r.type() == Type.STOP));
        inbox.recordSms(Type.STOP, PHONE, null);
        assertThatThrownBy(() -> job.applyDue()).hasMessage("stopped");
        CLOCK.advance(Duration.ofNanos(1_000));
        inbox.recordSms(Type.START, PHONE, null);

        job.applyDue();

        assertThat(rows()).isEqualTo(1);
        assertThat(send(marie)).isEqualTo(DeliveryResult.sent());
    }

    // Order

    /**
     * One microsecond apart, in the order of their ids; then in the reverse order of their ids. The gate says the same before
     * they are applied and after. Requests of the same microsecond are tested below.
     */
    @ParameterizedTest
    @CsvSource({"STOP, true", "START, false", "STOP START, false", "START STOP, true", "STOP START STOP, true",
            "STOP STOP START, false", "CARRIER_21610, true", "CARRIER_21610 START, false", "START CARRIER_21610, true",
            "STOP START CARRIER_21610, true", "START STOP START, false"})
    void theLastRequestOfAContactWins(String types, boolean optedOut) {
        List<Type> sequence = Arrays.stream(types.split(" ")).map(Type::valueOf).toList();
        for (boolean reversed : new boolean[] {false, true}) {
            CLOCK.set(NOW);
            for (Type type : reversed ? sequence.reversed() : sequence) {
                inbox.recordSms(type, PHONE, type == Type.CARRIER_21610 ? marie.getId() : null);
                CLOCK.advance(Duration.ofNanos(1_000));
            }
            if (reversed) {
                setReceivedAtInTheReverseOrderOfTheIds();
            }
            SENT.clear();

            assertThat(send(marie).outcome() == DeliveryResult.Outcome.REFUSED).as("before").isEqualTo(optedOut);
            job.applyDue();

            assertThat(rows()).isZero();
            assertThat(status(marie, ContactChannel.SMS) != ChannelConsentStatus.OK).as("applied").isEqualTo(optedOut);
            assertThat(send(marie).outcome() == DeliveryResult.Outcome.REFUSED).as("after").isEqualTo(optedOut);
            assertThat(SENT).hasSize(optedOut ? 0 : 2);
            jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = NULL, sms_opt_out_hidden = FALSE");
        }
    }

    private void setReceivedAtInTheReverseOrderOfTheIds() {
        List<Long> ids = jdbc.queryForList("SELECT id FROM inbound_opt_outs ORDER BY id DESC", Long.class);
        for (int i = 0; i < ids.size(); i++) {
            // One microsecond apart: the precision of the column.
            jdbc.update("UPDATE inbound_opt_outs SET received_at = ? WHERE id = ?",
                    LocalDateTime.ofInstant(NOW.plusNanos(1_000L * i), ZoneOffset.UTC), ids.get(i));
        }
    }

    /** Another instance has claimed the STOP, then stopped: the START must not overtake it. */
    @Test
    void aRequestNeverOvertakesAnEarlierOneOfItsContact() {
        CLOCK.set(NOW.minusNanos(1_000));
        inbox.recordSms(Type.STOP, PHONE, null);
        CLOCK.set(NOW);
        inbox.recordSms(Type.START, PHONE, null);
        long stop = jdbc.queryForObject("SELECT MIN(id) FROM inbound_opt_outs", Long.class);
        assertThat(inbox.claim(stop, NOW, NOW.plusSeconds(30))).isPresent();

        job.applyDue();
        CLOCK.advance(Duration.ofSeconds(30));
        job.applyDue();

        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs ORDER BY id", String.class))
                .containsExactly("STOP", "START");
        CLOCK.advance(Duration.ofSeconds(1));
        job.applyDue();
        assertThat(rows()).isZero();
        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.OK);
        assertThat(audits("WAITLIST_SMS_OPTED_OUT") + audits("WAITLIST_SMS_OPTED_IN")).isZero();
    }

    /**
     * Its INSERT was tried again for a while: a later STOP was received, applied and deleted meanwhile. Nothing in the inbox
     * says so any more, only the entries do.
     */
    @ParameterizedTest
    @EnumSource(value = Type.class, names = {"STOP", "CARRIER_21610"})
    void aStartReceivedBeforeTheLastOptOutDoesNotCancelIt(Type optOut, CapturedOutput output) {
        receiveAt(NOW.plusSeconds(10), optOut);
        job.applyDue();

        receiveAt(NOW.plusSeconds(5), Type.START);
        CLOCK.set(NOW.plusSeconds(20));
        job.applyDue();

        assertThat(rows()).isZero();
        assertThat(status(marie, ContactChannel.SMS)).isNotEqualTo(ChannelConsentStatus.OK);
        assertThat(send(marie).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        assertThat(SENT).isEmpty();
        assertThat(audits("WAITLIST_SMS_OPTED_IN")).isZero();
        assertThat(output.getOut().lines().filter(line -> line.contains("OPT_IN_IGNORED"))).singleElement().asString()
                .contains("WARN");
        assertThat(output).doesNotContain("SMS opt-in received", PHONE, "5550101");

        // The patient can still change their mind.
        receiveAt(NOW.plusSeconds(21), Type.START);
        job.applyDue();
        assertThat(send(marie)).isEqualTo(DeliveryResult.sent());
    }

    /** The entry keeps the date of the first STOP, which is the evidence: it is not the one to compare with. */
    @Test
    void aStartReceivedBetweenTwoStopsDoesNotCancelTheSecondOne() {
        receiveAt(NOW, Type.STOP);
        job.applyDue();
        receiveAt(NOW.plusSeconds(10), Type.STOP);
        job.applyDue();

        receiveAt(NOW.plusSeconds(5), Type.START);
        job.applyDue();

        assertThat(status(marie, ContactChannel.SMS)).isNotEqualTo(ChannelConsentStatus.OK);
        assertThat(entries.findById(marie.getId()).orElseThrow().getSmsOptedOutAt()).isEqualTo(NOW);
    }

    /** sms_opted_out_at is in seconds, but the order within a second is known. */
    @Test
    void theOrderWithinASecondIsKept() {
        receiveAt(NOW.plusMillis(800), Type.STOP);
        job.applyDue();

        receiveAt(NOW.plusMillis(300), Type.START);
        job.applyDue();
        assertThat(status(marie, ContactChannel.SMS)).isNotEqualTo(ChannelConsentStatus.OK);

        receiveAt(NOW.plusMillis(900), Type.START);
        job.applyDue();
        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.OK);
    }

    /** Written by the previous version, or by hand, in seconds: when nobody knows which one came last, the opt-out stays. */
    @Test
    void anOptOutKnownInSecondsOnlyNeedsALaterSecond() {
        jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = ?", LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));

        receiveAt(NOW.plusMillis(999), Type.START);
        job.applyDue();
        assertThat(status(marie, ContactChannel.SMS)).isNotEqualTo(ChannelConsentStatus.OK);

        receiveAt(NOW.plusSeconds(1), Type.START);
        job.applyDue();
        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.OK);
    }

    /** An entry created after the STOP gets its date, not its own: otherwise, this START would be ignored. */
    @Test
    void anEntryCreatedSinceHasTheDateOfTheStop() {
        receiveAt(NOW, Type.STOP);
        job.applyDue();
        WaitlistEntry later = TestData.consentingEntry(slot.getClinic(), slot.getService(), "Marie", EMAIL, PHONE,
                NotifyChannel.BOTH, NOW.plusSeconds(10));
        optOuts.applyTo(later, NOW.plusSeconds(10));
        entries.save(later);
        assertThat(status(later, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
        assertThat(entries.findById(later.getId()).orElseThrow().getSmsOptedOutAt()).isEqualTo(NOW);

        receiveAt(NOW.plusSeconds(5), Type.START);
        job.applyDue();

        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.OK);
        assertThat(status(later, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.OK);
    }

    /** Nothing in the application cancels an unsubscription: there is no late one to compare with. */
    @Test
    void aStartNeverCancelsAnUnsubscription() {
        inbox.recordUnsubscription(marie.getId(), clinicId(), EMAIL, OptOutDeadline.start());
        receiveAt(NOW.plusSeconds(5), Type.START);

        job.applyDue();

        assertThat(rows()).isZero();
        assertThat(status(marie, ContactChannel.EMAIL)).isEqualTo(ChannelConsentStatus.OPTED_OUT);
        assertThat(Arrays.stream(Type.values()).filter(type -> type.channel() == ContactChannel.EMAIL))
                .containsExactly(Type.UNSUBSCRIBE);
    }

    /** A retried INSERT gets a higher id: the id says nothing about which one the patient sent last. */
    @ParameterizedTest
    @EnumSource(value = Type.class, names = {"STOP", "CARRIER_21610"})
    void aStartOfTheSameMicrosecondDoesNotCancelAnAppliedOptOut(Type optOut, CapturedOutput output) {
        Instant same = NOW.plusSeconds(1).plusNanos(123_000);
        receiveAt(same, optOut);
        long stop = lastId();
        job.applyDue();
        assertThat(rows()).isZero();

        receiveAt(same, Type.START);
        assertThat(lastId()).isGreaterThan(stop);
        job.applyDue();

        assertThat(rows()).isZero();
        assertThat(status(marie, ContactChannel.SMS)).isNotEqualTo(ChannelConsentStatus.OK);
        assertThat(send(marie).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        assertThat(SENT).isEmpty();
        assertThat(audits("WAITLIST_SMS_OPTED_IN")).isZero();
        assertThat(output).contains("OPT_IN_IGNORED").doesNotContain(PHONE, "5550101");

        receiveAt(same.plusNanos(1_000), Type.START);
        job.applyDue();
        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.OK);
        assertThat(send(marie)).isEqualTo(DeliveryResult.sent());
    }

    @ParameterizedTest
    @EnumSource(value = Type.class, names = {"STOP", "CARRIER_21610"})
    void aStartOfTheSameMicrosecondDoesNotCancelAPendingOptOut(Type optOut) {
        Instant same = NOW.plusSeconds(1).plusNanos(123_000);
        receiveAt(same, optOut);
        long stop = lastId();
        receiveAt(same, Type.START);
        assertThat(lastId()).isGreaterThan(stop);

        assertThat(send(marie).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        assertThat(SENT).isEmpty();

        job.applyDue();
        assertThat(rows()).isZero();
        assertThat(status(marie, ContactChannel.SMS)).isNotEqualTo(ChannelConsentStatus.OK);
        assertThat(send(marie).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);

        receiveAt(same.plusNanos(1_000), Type.START);
        job.applyDue();
        assertThat(send(marie)).isEqualTo(DeliveryResult.sent());
    }

    /** The gate names the first pending opt-out, but compares with the last one. */
    @Test
    void aPendingStartIsComparedWithTheLastPendingOptOut() {
        Instant same = NOW.plusSeconds(2);
        receiveAt(NOW.plusSeconds(1), Type.STOP);
        receiveAt(same, Type.CARRIER_21610);
        receiveAt(same, Type.START);

        assertThat(send(marie).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        assertThat(SENT).isEmpty();
        job.applyDue();
        assertThat(status(marie, ContactChannel.SMS)).isNotEqualTo(ChannelConsentStatus.OK);

        receiveAt(same.plusNanos(1_000), Type.START);
        assertThat(send(marie).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        job.applyDue();

        receiveAt(same.plusSeconds(1), Type.STOP);
        receiveAt(same.plusSeconds(1).plusNanos(1_000), Type.START);
        assertThat(send(marie)).isEqualTo(DeliveryResult.sent());
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    void aStartAndAnOptOutOfTheSameMicrosecondKeepTheOptOutInAnyOrderOfIds(boolean startFirst) {
        Instant same = NOW.plusSeconds(1).plusNanos(123_000);
        if (startFirst) {
            receiveAt(same, Type.START);
            receiveAt(same, Type.STOP);
        } else {
            receiveAt(same, Type.STOP);
            receiveAt(same, Type.START);
        }
        assertThat(send(marie).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        job.applyDue();
        assertThat(status(marie, ContactChannel.SMS)).isNotEqualTo(ChannelConsentStatus.OK);
        assertThat(SENT).isEmpty();
    }

    /** An unknown type: reported, and kept as it is for inspection. The other contacts go on. */
    @ParameterizedTest
    @CsvSource({"UNKNOWN", "stop", "''"})
    void aRequestOfAnUnknownTypeIsReportedAndKept(String unknown, CapturedOutput output) {
        WaitlistEntry other = entry(OTHER_PHONE);
        jdbc.update("INSERT INTO inbound_opt_outs (type, contact_key, received_at) VALUES (?, ?, ?)",
                unknown, PHONE, LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        long id = lastId();
        inbox.recordSms(Type.STOP, OTHER_PHONE, null);

        job.applyDue();

        assertThat(status(other, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
        assertThat(jdbc.queryForList("SELECT id FROM inbound_opt_outs", Long.class)).containsExactly(id);
        assertThat(jdbc.queryForObject("SELECT type FROM inbound_opt_outs WHERE id = ?", String.class, id))
                .isEqualTo(unknown);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inbound_opt_outs WHERE processed_at IS NULL", Integer.class))
                .isEqualTo(1);
        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.OK);
        assertThat(output.getOut().lines().filter(line -> line.contains("OPT_OUT_NOT_APPLIED"))).singleElement().asString()
                .contains("ERROR", "id=" + id);
        verify(alerts, times(1)).recordFailure(Channel.SMS, "OPT_OUT_NOT_APPLIED");

        assertThat(send(marie).outcome()).isNotEqualTo(DeliveryResult.Outcome.SENT);
        assertThat(SENT).isEmpty();

        // Not at each run, and not deleted by the purge, even after a long time.
        job.applyDue();
        verify(alerts, times(1)).recordFailure(Channel.SMS, "OPT_OUT_NOT_APPLIED");
        CLOCK.advance(Duration.ofHours(48));
        job.purgeProcessed();
        job.applyDue();

        assertThat(jdbc.queryForList("SELECT id FROM inbound_opt_outs", Long.class)).containsExactly(id);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inbound_opt_outs WHERE processed_at IS NULL", Integer.class))
                .isEqualTo(1);
        verify(alerts, times(2)).recordFailure(Channel.SMS, "OPT_OUT_NOT_APPLIED");
        verify(alerts, times(1)).recordFailure(Channel.SMS, "OPT_OUT_DELAYED");
        assertThat(output).doesNotContain(PHONE, OTHER_PHONE, "555010");
        assertThat(entries.findById(marie.getId()).orElseThrow().getSmsOptedOutAt()).isNull();
    }

    /** An earlier request of the same contact is applied, and the unknown one stays the next for that contact. */
    @Test
    void anUnknownTypeAfterAnotherRequestOfTheSameContactIsKept() {
        WaitlistEntry other = entry(OTHER_PHONE);
        inbox.recordSms(Type.STOP, PHONE, null);
        CLOCK.advance(Duration.ofSeconds(1));
        jdbc.update("INSERT INTO inbound_opt_outs (type, contact_key, received_at) VALUES ('UNKNOWN', ?, ?)",
                PHONE, LocalDateTime.ofInstant(CLOCK.instant(), ZoneOffset.UTC));
        long id = lastId();
        CLOCK.advance(Duration.ofSeconds(1));
        inbox.recordSms(Type.START, PHONE, null);
        inbox.recordSms(Type.STOP, OTHER_PHONE, null);

        job.applyDue();
        job.applyDue();

        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs ORDER BY id", String.class))
                .containsExactly("UNKNOWN", "START");
        assertThat(jdbc.queryForObject("SELECT id FROM inbound_opt_outs WHERE type = 'UNKNOWN'", Long.class)).isEqualTo(id);
        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
        assertThat(status(other, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
        verify(alerts, times(1)).recordFailure(Channel.SMS, "OPT_OUT_NOT_APPLIED");
    }

    /** An unsubscription is about one clinic: so is a request about an email that is not understood. */
    @Test
    void anUnknownTypeAboutAnEmailOnlyConcernsItsClinic(CapturedOutput output) {
        WaitlistEntry elsewhere = marieInAnotherClinic();
        long unknown = receiveUnknown(EMAIL, clinicId());

        assertThat(email(marie, EMAIL).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        assertThat(email(elsewhere, EMAIL)).isEqualTo(DeliveryResult.sent());
        assertThat(send(marie)).isEqualTo(DeliveryResult.sent());

        CLOCK.advance(Duration.ofSeconds(1));
        inbox.recordUnsubscription(marie.getId(), clinicId(), EMAIL, OptOutDeadline.start());
        long waiting = lastId();
        inbox.recordUnsubscription(elsewhere.getId(), elsewhere.getClinic().getId(), EMAIL, OptOutDeadline.start());
        job.applyDue();
        job.applyDue();

        assertThat(status(elsewhere, ContactChannel.EMAIL)).isEqualTo(ChannelConsentStatus.OPTED_OUT);
        assertThat(jdbc.queryForList("SELECT id FROM inbound_opt_outs ORDER BY id", Long.class))
                .containsExactly(unknown, waiting);
        assertThat(output.getOut().lines().filter(line -> line.contains("OPT_OUT_NOT_APPLIED"))).singleElement().asString()
                .contains("ERROR", "id=" + unknown);
        verify(alerts, times(1)).recordFailure(Channel.EMAIL, "OPT_OUT_NOT_APPLIED");
        assertThat(output).doesNotContain(EMAIL);
    }

    /** Nobody knows which clinic it is about: when in doubt, nothing is sent. The SMS are not concerned. */
    @Test
    void anUnknownTypeAboutAnEmailWithoutAClinicConcernsThemAll() {
        WaitlistEntry elsewhere = marieInAnotherClinic();
        long unknown = receiveUnknown(EMAIL, null);

        assertThat(email(marie, EMAIL).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        assertThat(email(elsewhere, EMAIL).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        assertThat(send(marie)).isEqualTo(DeliveryResult.sent());

        CLOCK.advance(Duration.ofSeconds(1));
        inbox.recordUnsubscription(elsewhere.getId(), elsewhere.getClinic().getId(), EMAIL, OptOutDeadline.start());
        // What waits behind it is not claimed in vain at each run.
        assertThat(inbox.findDue(CLOCK.instant(), 0, 10)).containsExactly(unknown);
        job.applyDue();

        assertThat(rows()).isEqualTo(2);
        verify(alerts, times(1)).recordFailure(Channel.EMAIL, "OPT_OUT_NOT_APPLIED");
    }

    /** Like a STOP: about the number, in all the clinics, even if a clinic is written in the row. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void anUnknownTypeAboutAPhoneConcernsAllTheClinics(boolean withClinic) {
        WaitlistEntry elsewhere = marieInAnotherClinic();
        long unknown = receiveUnknown(PHONE, withClinic ? clinicId() : null);

        assertThat(send(marie).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        assertThat(send(elsewhere).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        assertThat(email(marie, EMAIL)).isEqualTo(DeliveryResult.sent());

        CLOCK.advance(Duration.ofSeconds(1));
        inbox.recordSms(Type.STOP, PHONE, null);
        assertThat(inbox.findDue(CLOCK.instant(), 0, 10)).containsExactly(unknown);
        job.applyDue();

        assertThat(rows()).isEqualTo(2);
        verify(alerts, times(1)).recordFailure(Channel.SMS, "OPT_OUT_NOT_APPLIED");
    }

    /**
     * Nobody knows what the unknown request asks: a START received after it cancels neither it nor the STOP before it. Right
     * before the sending, and however often the task runs.
     */
    @ParameterizedTest
    @CsvSource({"UNKNOWN START, false", "UNKNOWN START, true", "STOP UNKNOWN START, false", "UNKNOWN STOP START, false"})
    void aStartNeverCancelsAnUnknownTypeAboutAPhone(String sequence, boolean withClinic) {
        WaitlistEntry elsewhere = marieInAnotherClinic();
        for (String type : sequence.split(" ")) {
            CLOCK.advance(Duration.ofSeconds(1));
            if (type.equals("UNKNOWN")) {
                receiveUnknown(PHONE, withClinic ? clinicId() : null);
            } else {
                inbox.recordSms(Type.valueOf(type), PHONE, null);
            }
        }

        for (int run = 0; run < 3; run++) {
            assertThat(send(marie)).as("before run " + run).isEqualTo(DeliveryResult.refused("SMS_UNAVAILABLE"));
            assertThat(send(elsewhere)).as("before run " + run).isEqualTo(DeliveryResult.refused("SMS_UNAVAILABLE"));
            job.applyDue();
            // Beyond the lease: the unknown request is claimed again.
            CLOCK.advance(Duration.ofSeconds(31));
        }

        assertThat(SENT).isEmpty();
        assertThat(jdbc.queryForList("SELECT type FROM inbound_opt_outs ORDER BY id", String.class))
                .as("the START still waits").contains("UNKNOWN").endsWith("START");
        assertThat(audits("WAITLIST_SMS_OPTED_IN")).isZero();
        // About the number only.
        assertThat(email(marie, EMAIL)).isEqualTo(DeliveryResult.sent());
    }

    private long receiveUnknown(String contact, Long clinicId) {
        jdbc.update("INSERT INTO inbound_opt_outs (type, contact_key, clinic_id, received_at) VALUES ('UNKNOWN', ?, ?, ?)",
                contact, clinicId, LocalDateTime.ofInstant(CLOCK.instant(), ZoneOffset.UTC));
        return lastId();
    }

    private long lastId() {
        return jdbc.queryForObject("SELECT MAX(id) FROM inbound_opt_outs", Long.class);
    }

    private void receiveAt(Instant instant, Type type) {
        CLOCK.set(instant);
        inbox.recordSms(type, PHONE, type == Type.CARRIER_21610 ? marie.getId() : null);
    }

    // Fairness between the contacts

    /** More rows than a run reads, and none can be applied: the first one is claimed by an instance that stopped. */
    @Test
    void theRowsOfAContactThatIsClaimedDoNotHideTheOthers() {
        WaitlistEntry other = entry(OTHER_PHONE);
        inbox.recordSms(Type.STOP, PHONE, null);
        long first = jdbc.queryForObject("SELECT MIN(id) FROM inbound_opt_outs", Long.class);
        assertThat(inbox.claim(first, NOW, NOW.plusSeconds(30))).isPresent();
        for (int i = 0; i < 250; i++) {
            inbox.recordSms(Type.START, PHONE, null);
        }
        inbox.recordSms(Type.STOP, OTHER_PHONE, null);

        job.applyDue();

        assertThat(status(other, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
        assertThat(rows()).as("those of the claimed contact").isEqualTo(251);
        verify(optOuts, times(1)).tryApply(any());
    }

    /** Each one waits for its entries, until the time of the run is over: the next run starts with the others. */
    @Test
    void theContactsThatTakeAllTheTimeOfARunDoNotHideTheOthers() {
        OptOutTimeoutException busy = mock();
        List<String> blocked = new ArrayList<>();
        doAnswer(call -> {
            InboundOptOut request = call.getArgument(0);
            if (OTHER_PHONE.equals(request.contactKey())) {
                return call.callRealMethod();
            }
            blocked.add(request.contactKey());
            Thread.sleep(1_300);
            throw busy;
        }).when(optOuts).tryApply(any());
        WaitlistEntry other = entry(OTHER_PHONE);
        for (int i = 0; i < 6; i++) {
            inbox.recordSms(Type.STOP, "+1514555030" + i, null);
        }
        inbox.recordSms(Type.STOP, OTHER_PHONE, null);

        job.applyDue();
        assertThat(status(other, ContactChannel.SMS)).as("the run was too short").isEqualTo(ChannelConsentStatus.OK);
        job.applyDue();

        assertThat(status(other, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
        assertThat(rows()).as("none is lost").isEqualTo(6);
        assertThat(blocked).as("each one in turn").startsWith("+15145550300", "+15145550301", "+15145550302",
                "+15145550303", "+15145550304", "+15145550305");
    }

    /** Neither the same email in another clinic, nor one that MySQL finds equal, belongs to the contact that waits. */
    @Test
    void onlyTheSameContactWaits() {
        WaitlistEntry elsewhere = marieInAnotherClinic();
        WaitlistEntry accent = entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), "Marié",
                "marié@example.com", OTHER_PHONE, NotifyChannel.BOTH, NOW));
        inbox.recordUnsubscription(marie.getId(), clinicId(), EMAIL, OptOutDeadline.start());
        long first = jdbc.queryForObject("SELECT MIN(id) FROM inbound_opt_outs", Long.class);
        assertThat(inbox.claim(first, NOW, NOW.plusSeconds(30))).isPresent();
        inbox.recordUnsubscription(marie.getId(), clinicId(), EMAIL, OptOutDeadline.start());
        inbox.recordUnsubscription(accent.getId(), clinicId(), "marié@example.com", OptOutDeadline.start());
        inbox.recordUnsubscription(elsewhere.getId(), elsewhere.getClinic().getId(), EMAIL, OptOutDeadline.start());

        job.applyDue();

        assertThat(status(marie, ContactChannel.EMAIL)).isEqualTo(ChannelConsentStatus.OK);
        assertThat(status(accent, ContactChannel.EMAIL)).isEqualTo(ChannelConsentStatus.OPTED_OUT);
        assertThat(status(elsewhere, ContactChannel.EMAIL)).isEqualTo(ChannelConsentStatus.OPTED_OUT);
        assertThat(rows()).isEqualTo(2);
    }

    /** Several instances, and contacts whose last request differs. */
    @RepeatedTest(5)
    void severalInstancesApplyEachRequestOnceAndInOrder() throws Exception {
        List<WaitlistEntry> patients = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            WaitlistEntry patient = entry("+1514555020" + i);
            patients.add(patient);
            jdbc.update("INSERT INTO sms_dispatches (waitlist_entry_id, sent_at) VALUES (?, '2027-01-15 11:00:00')",
                    patient.getId());
        }
        for (int round = 0; round < 4; round++) {
            CLOCK.advance(Duration.ofNanos(1_000));
            for (int i = 0; i < patients.size(); i++) {
                // Even: STOP, START, STOP, START. Odd: START, STOP, START, STOP. Another result in the reverse order.
                inbox.recordSms((round + i) % 2 == 0 ? Type.STOP : Type.START, patients.get(i).getPatientPhone(), null);
            }
        }
        int instances = 4;
        CyclicBarrier start = new CyclicBarrier(instances);
        List<Future<?>> runs = new ArrayList<>();
        for (int i = 0; i < instances; i++) {
            runs.add(threads.submit(() -> {
                start.await();
                long begin = System.nanoTime();
                while (rows() > 0) {
                    assertThat(System.nanoTime() - begin).as("nanoseconds to apply them all").isLessThan(10_000_000_000L);
                    job.applyDue();
                }
                return null;
            }));
        }
        for (Future<?> run : runs) {
            run.get(30, TimeUnit.SECONDS);
        }

        for (int i = 0; i < patients.size(); i++) {
            assertThat(status(patients.get(i), ContactChannel.SMS)).isEqualTo(
                    i % 2 == 0 ? ChannelConsentStatus.OK : ChannelConsentStatus.OPTED_OUT);
        }
        // Even: twice out, twice in. Odd: twice out, once in, as their first START changes nothing.
        assertThat(audits("WAITLIST_SMS_OPTED_OUT")).isEqualTo(3 * 2 + 3 * 2);
        assertThat(audits("WAITLIST_SMS_OPTED_IN")).isEqualTo(3 * 2 + 3);
    }

    /** Its lease is over, and another instance has the row: this one must change nothing. */
    @Test
    void anInstanceThatLostItsClaimChangesNothing() {
        inbox.recordSms(Type.STOP, PHONE, null);
        long id = jdbc.queryForObject("SELECT id FROM inbound_opt_outs", Long.class);
        InboundOptOut stale = inbox.claim(id, NOW, NOW.plusSeconds(30)).orElseThrow();
        assertThat(inbox.claim(id, NOW.plusSeconds(30), NOW.plusSeconds(60))).isEmpty();
        assertThat(inbox.claim(id, NOW.plusSeconds(31), NOW.plusSeconds(61))).isPresent();

        assertThatThrownBy(() -> optOuts.tryApply(stale)).isInstanceOf(IllegalStateException.class);
        inbox.release(stale);

        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.OK);
        assertThat(inbox.claim(id, NOW.plusSeconds(32), NOW.plusSeconds(62))).isEmpty();
    }

    // Failures

    /** Without any limit: the patient never has to reply again. The other contacts do not wait for this one. */
    @Test
    void aRequestThatFailsIsTriedAgainUntilItIsApplied(CapturedOutput output) {
        WaitlistEntry other = entry(OTHER_PHONE);
        doThrow(new IllegalStateException("Refused: " + PHONE)).when(optOuts)
                .tryApply(argThat(request -> request != null && PHONE.equals(request.contactKey())));
        inbox.recordSms(Type.STOP, PHONE, null);
        inbox.recordSms(Type.STOP, OTHER_PHONE, null);

        for (int attempt = 0; attempt < 50; attempt++) {
            job.applyDue();
            // Not before the end of the lease: a permanent failure must not fill the logs.
            job.applyDue();
            CLOCK.advance(Duration.ofSeconds(31));
        }

        assertThat(status(other, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
        assertThat(rows()).isEqualTo(1);
        assertThat(send(marie).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        assertThat(output.getOut().lines().filter(line -> line.contains("OPT_OUT_NOT_APPLIED"))).hasSize(50)
                .allMatch(line -> line.contains("ERROR") && line.contains("IllegalStateException"));
        assertThat(output).doesNotContain(PHONE, "5550101");
        verify(alerts, times(50)).recordFailure(Channel.SMS, "OPT_OUT_NOT_APPLIED");
        reset(optOuts);

        job.applyDue();

        assertThat(rows()).isZero();
        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
    }

    /**
     * Whatever the reason, even without any failure, as here: a message is always being sent to the contact. Once per
     * channel and per 5 minutes, and not at each run.
     */
    @Test
    void aRequestThatWaitsForTooLongIsReported(CapturedOutput output) {
        doReturn(OptionalInt.empty()).when(optOuts).tryApply(any());
        inbox.recordSms(Type.STOP, PHONE, null);
        inbox.recordSms(Type.STOP, OTHER_PHONE, null);

        CLOCK.advance(Duration.ofMinutes(5));
        job.applyDue();
        verify(alerts, never()).recordFailure(any(), any());

        CLOCK.advance(Duration.ofSeconds(1));
        for (int i = 0; i < 3; i++) {
            job.applyDue();
        }
        verify(alerts, times(1)).recordFailure(Channel.SMS, "OPT_OUT_DELAYED");
        assertThat(output.getOut().lines().filter(line -> line.contains("OPT_OUT_DELAYED"))).singleElement().asString()
                .contains("ERROR", "channel=SMS", "count=2");

        // Another channel is not hidden by the first one.
        inbox.recordUnsubscription(marie.getId(), clinicId(), EMAIL, OptOutDeadline.start());
        CLOCK.advance(Duration.ofMinutes(5).plusSeconds(1));
        job.applyDue();
        verify(alerts, times(2)).recordFailure(Channel.SMS, "OPT_OUT_DELAYED");
        verify(alerts, times(1)).recordFailure(Channel.EMAIL, "OPT_OUT_DELAYED");
        verifyNoMoreInteractions(alerts);
        assertThat(output).doesNotContain(PHONE, OTHER_PHONE, EMAIL, "555010");
    }

    /** The type does not tell the channel, the contact does, as for OPT_OUT_NOT_APPLIED: once for each of them. */
    @Test
    void aRequestOfAnUnknownTypeThatWaitsForTooLongIsReportedOnTheChannelOfItsContact(CapturedOutput output) {
        receiveUnknown(EMAIL, clinicId());
        receiveUnknown(EMAIL, null);
        // An entry without a valid email.
        receiveUnknown(null, clinicId());
        CLOCK.advance(Duration.ofMinutes(5).plusSeconds(1));

        job.applyDue();

        verify(alerts, times(1)).recordFailure(Channel.EMAIL, "OPT_OUT_DELAYED");
        verify(alerts, never()).recordFailure(Channel.SMS, "OPT_OUT_DELAYED");
        assertThat(delayed(output)).singleElement().asString().contains("channel=EMAIL", "count=3");

        // Of the same type, but about a phone: counted apart, with the other requests of its channel.
        long phone = receiveUnknown(PHONE, null);
        inbox.recordSms(Type.STOP, PHONE, null);
        inbox.recordUnsubscription(marie.getId(), clinicId(), EMAIL, OptOutDeadline.start());
        CLOCK.advance(Duration.ofMinutes(5).plusSeconds(1));
        job.applyDue();

        verify(alerts, times(1)).recordFailure(Channel.SMS, "OPT_OUT_DELAYED");
        verify(alerts, times(2)).recordFailure(Channel.EMAIL, "OPT_OUT_DELAYED");
        assertThat(delayed(output)).hasSize(3)
                .anyMatch(line -> line.contains("channel=SMS count=2 oldestId=" + phone))
                .anyMatch(line -> line.contains("channel=EMAIL count=4"));
        assertThat(output).doesNotContain(PHONE, EMAIL, "555010");
    }

    /**
     * The same unsubscription, repeated by the patient and at the same time by several requests: each one is a row, on
     * purpose (docs/decisions.md). None is lost behind an unknown request, and together they change what a single one does.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aRepeatedUnsubscriptionChangesNothingMore(boolean behindAnUnknownOne) throws Exception {
        WaitlistEntry elsewhere = marieInAnotherClinic();
        long unknown = behindAnUnknownOne ? receiveUnknown(EMAIL, clinicId()) : 0;
        inbox.recordUnsubscription(marie.getId(), clinicId(), EMAIL, OptOutDeadline.start());
        CLOCK.advance(Duration.ofMinutes(1));
        int repeated = 5;
        CyclicBarrier start = new CyclicBarrier(repeated);
        List<Future<?>> requests = new ArrayList<>();
        for (int i = 0; i < repeated; i++) {
            requests.add(threads.submit(() -> {
                start.await();
                inbox.recordUnsubscription(marie.getId(), clinicId(), EMAIL, OptOutDeadline.start());
                return null;
            }));
        }
        for (Future<?> request : requests) {
            request.get(10, TimeUnit.SECONDS);
        }
        assertThat(email(marie, EMAIL).outcome()).isEqualTo(DeliveryResult.Outcome.REFUSED);
        assertThat(rows()).isEqualTo(1 + repeated + (behindAnUnknownOne ? 1 : 0));

        if (behindAnUnknownOne) {
            job.applyDue();
            assertThat(rows()).as("all behind the unknown one").isEqualTo(2 + repeated);
            // Corrected by an administrator (docs/DEPLOYMENT.md, section 7), and claimed again after the lease.
            jdbc.update("UPDATE inbound_opt_outs SET type = 'UNSUBSCRIBE' WHERE id = ?", unknown);
            CLOCK.advance(Duration.ofSeconds(31));
        }
        job.applyDue();

        assertThat(rows()).as("all applied by a single run").isZero();
        assertThat(entries.findById(marie.getId()).orElseThrow().getEmailUnsubscribedAt())
                .as("the evidence is the first request").isEqualTo(NOW);
        assertThat(audits("WAITLIST_EMAIL_UNSUBSCRIBED")).isEqualTo(1);
        assertThat(email(marie, EMAIL)).isEqualTo(DeliveryResult.refused("OPTED_OUT"));
        assertThat(email(elsewhere, EMAIL)).as("another clinic").isEqualTo(DeliveryResult.sent());
    }

    private static List<String> delayed(CapturedOutput output) {
        return output.getOut().lines().filter(line -> line.contains("OPT_OUT_DELAYED")).toList();
    }

    /** A message is being sent to the contact: nothing is wrong, and the others go on. */
    @Test
    void aRequestWhoseContactIsBusyDoesNotDelayTheOthers(CapturedOutput output) {
        WaitlistEntry other = entry(OTHER_PHONE);
        inbox.recordSms(Type.STOP, PHONE, null);
        inbox.recordSms(Type.STOP, OTHER_PHONE, null);

        optOuts.withoutConcurrentOptOut(ContactChannel.SMS, marie.getId(), PHONE, () -> {
            try {
                return threads.submit(() -> job.applyDue()).get(2, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        assertThat(status(other, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
        assertThat(status(marie, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.OK);
        assertThat(output).doesNotContain("OPT_OUT_");
        verify(alerts, never()).recordFailure(any(), any());
        // At once: the clock does not move.
        job.applyDue();
        assertThat(rows()).isZero();
    }

    /** No foreign key: the clinic can be deleted meanwhile, and its requests must not fail for ever. */
    @Test
    void theRequestsOfADeletedClinicAreDeletedToo(CapturedOutput output) {
        inbox.recordUnsubscription(marie.getId(), clinicId(), EMAIL, OptOutDeadline.start());
        inbox.recordUnsubscription(marie.getId(), clinicId(), null, OptOutDeadline.start());
        inbox.recordSms(Type.CARRIER_21610, PHONE, marie.getId());
        jdbc.update("DELETE FROM slots");
        jdbc.update("DELETE FROM waitlist_entries");
        jdbc.update("DELETE FROM clinics");
        assertThat(rows()).isEqualTo(3);

        job.applyDue();

        assertThat(rows()).isZero();
        assertThat(output).doesNotContain("OPT_OUT_");
    }

    // What the gate reads in the inbox

    /** Same code as once the STOP is applied: only the clinic that sent the last SMS may know of it. */
    @ParameterizedTest
    @CsvSource({"STOP, true", "STOP, false", "CARRIER_21610, true", "CARRIER_21610, false"})
    void aPendingOptOutIsOnlyNamedToItsClinic(Type type, boolean known) {
        WaitlistEntry elsewhere = marieInAnotherClinic();
        if (known) {
            send(elsewhere);
            CLOCK.advance(Duration.ofSeconds(1));
            send(marie);
        }
        SENT.clear();
        inbox.recordSms(type, PHONE, type == Type.CARRIER_21610 && known ? marie.getId() : null);

        for (int i = 0; i < 2; i++) {
            assertThat(send(marie)).isEqualTo(DeliveryResult.refused(known ? "OPTED_OUT" : "SMS_UNAVAILABLE"));
            assertThat(send(elsewhere)).isEqualTo(DeliveryResult.refused("SMS_UNAVAILABLE"));
            // The same once it is applied.
            job.applyDue();
        }
        assertThat(SENT).isEmpty();
        assertThat(status(marie, ContactChannel.SMS))
                .isEqualTo(known ? ChannelConsentStatus.OPTED_OUT : ChannelConsentStatus.UNAVAILABLE);
        assertThat(status(elsewhere, ContactChannel.SMS)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
    }

    /** Neither the SMS, nor the emails of another clinic, nor another address that MySQL finds equal. */
    @Test
    void aPendingUnsubscriptionOnlyBlocksTheEmailsOfItsClinic() {
        WaitlistEntry elsewhere = marieInAnotherClinic();
        WaitlistEntry accent = entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), "Marié",
                "marié@example.com", OTHER_PHONE, NotifyChannel.BOTH, NOW));
        inbox.recordUnsubscription(marie.getId(), clinicId(), EMAIL, OptOutDeadline.start());

        for (int i = 0; i < 2; i++) {
            assertThat(email(marie, EMAIL)).isEqualTo(DeliveryResult.refused("OPTED_OUT"));
            assertThat(email(elsewhere, EMAIL)).isEqualTo(DeliveryResult.sent());
            assertThat(email(accent, "marié@example.com")).isEqualTo(DeliveryResult.sent());
            assertThat(send(marie)).isEqualTo(DeliveryResult.sent());
            job.applyDue();
        }
    }

    /** The evidence of the opt-out is when the patient asked, not when the task ran. */
    @Test
    void theOptOutHasTheDateOfTheRequest() {
        inbox.recordSms(Type.STOP, PHONE, null);
        CLOCK.advance(Duration.ofMinutes(5));

        job.applyDue();

        Instant optedOutAt = entries.findById(marie.getId()).orElseThrow().getSmsOptedOutAt();
        assertThat(optedOutAt).isEqualTo(NOW);
    }

    /** It could end in a log, or in the message of an exception. */
    @Test
    void aRequestDoesNotShowItsContact() {
        assertThat(new InboundOptOut(7, Type.STOP, PHONE, null, null, NOW, NOW)).hasToString(
                "InboundOptOut[id=7, type=STOP]");
    }

    private int rows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM inbound_opt_outs", Integer.class);
    }

    private int audits(String action) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE action = ?", Integer.class, action);
    }

    private Long clinicId() {
        return slot.getClinic().getId();
    }

    private ChannelConsentStatus status(WaitlistEntry entry, ContactChannel channel) {
        return entries.findById(entry.getId()).orElseThrow().consentStatus(channel);
    }

    private WaitlistEntry entry(String phone) {
        return entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), "Marie", EMAIL, phone,
                NotifyChannel.BOTH, NOW));
    }

    private WaitlistEntry marieInAnotherClinic() {
        Clinic clinic = clinics.save(new Clinic("Clinique Laurier", "laurier", "admin@laurier.ca"));
        Service service = services.save(new Service(clinic, "Nettoyage dentaire", 30));
        return entries.save(TestData.consentingEntry(clinic, service, "Marie", EMAIL, PHONE, NotifyChannel.BOTH, NOW));
    }

    private DeliveryResult send(WaitlistEntry entry) {
        return gate.send(new OfferNotification(Channel.SMS, entry.getPatientPhone(), "http://localhost:3000/claim/abc",
                "Marie", "Clinique Rosemont", "Nettoyage", NOW.plusSeconds(3600), NOW.plusSeconds(1800), entry.getId(),
                null, null), Optional::empty);
    }

    private DeliveryResult email(WaitlistEntry entry, String recipient) {
        return gate.send(new OfferNotification(Channel.EMAIL, recipient, "http://localhost:3000/claim/abc", "Marie",
                "Clinique Rosemont", "Nettoyage", NOW.plusSeconds(3600), NOW.plusSeconds(1800), entry.getId(),
                "http://localhost:3000/unsubscribe/def", "http://localhost:8080/api/public/unsubscribe/def"),
                Optional::empty);
    }
}
