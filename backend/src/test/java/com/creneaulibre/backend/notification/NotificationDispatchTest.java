package com.creneaulibre.backend.notification;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.MutableClock;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Service;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.notification.DeliveryResult.Outcome;
import com.creneaulibre.backend.notification.NotificationOutbox.Claim;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.SlotOfferRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.service.PublicLinks;
import com.creneaulibre.backend.service.SlotClaimService;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What the dispatcher decides for one row of the real outbox, with a provider that the test controls. The real senders
 * are covered by NotificationRetryTest and WebhookRetryTest.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class NotificationDispatchTest {

    private static final Duration LEASE = Duration.ofSeconds(60);
    private static final Instant OFFER_END = NOW.plus(Duration.ofMinutes(30));

    private interface Provider {
        DeliveryResult send(OfferNotification notification);
    }

    private static final MutableClock CLOCK = new MutableClock(NOW);
    private static final List<OfferNotification> RECEIVED = new CopyOnWriteArrayList<>();
    private static volatile Provider provider;
    private static volatile boolean deduplicates;

    @TestBean(name = "fixedClock")
    private Clock clock;

    static Clock clock() {
        return CLOCK;
    }

    @TestBean
    private NotificationSender sender;

    static NotificationSender sender() {
        return new NotificationSender() {
            @Override
            public DeliveryResult send(OfferNotification notification) {
                RECEIVED.add(notification);
                return provider.send(notification);
            }

            @Override
            public boolean deduplicatesRetries(Channel channel) {
                return deduplicates;
            }
        };
    }

    /** What is counted in the grouped alert. */
    @MockitoBean
    private OpsAlertService alerts;

    @Autowired
    private NotificationDispatcher dispatcher;

    @Autowired
    private NotificationOutbox outbox;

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
    private SlotOfferRepository offers;

    @Autowired
    private PublicLinks links;

    @Autowired
    private RetryProperties retry;

    @Autowired
    private NotificationProperties notifications;

    @Autowired
    private RetryBackoff backoff;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private ContactOptOuts optOuts;

    @Autowired
    private SlotClaimService claims;

    @BeforeEach
    void reset() {
        data.clear();
        CLOCK.set(NOW);
        RECEIVED.clear();
        provider = notification -> DeliveryResult.sent();
        deduplicates = false;
    }

    @AfterEach
    void clear() {
        data.clear();
    }

    // The lease

    /**
     * The first worker is so slow that its lease ends during the call, and another one takes the row over. Whatever the
     * provider then answers to the first one, the row belongs to the second one: it is PENDING for both, and only
     * claimed_until tells their claims apart.
     */
    @ParameterizedTest
    @EnumSource(Outcome.class)
    void aStaleWorkerChangesNothingOnceItsLeaseWasTakenOver(Outcome outcome, CapturedOutput output) {
        long id = message(Channel.EMAIL);
        AtomicReference<Claim> second = new AtomicReference<>();
        AtomicReference<Map<String, Object>> takenOver = new AtomicReference<>();
        provider = notification -> {
            CLOCK.advance(LEASE.plusSeconds(1));
            second.set(claim(id));
            takenOver.set(row(id));
            return new DeliveryResult(outcome, outcome == Outcome.SENT ? null : "STALE", null);
        };

        dispatcher.dispatch(id);

        assertThat(takenOver.get()).containsEntry("status", "PENDING");
        assertThat(row(id)).isEqualTo(takenOver.get());
        assertThat(output).contains("NOTIFICATION_CLAIM_LOST outboxId=" + id + " ").doesNotContain("STALE");
        verify(alerts, never()).recordFailure(any(), any());
        // The second worker still holds the row.
        assertThat(outbox.sent(second.get(), 2, CLOCK.instant())).isTrue();
    }

    /** Taken over before the message was handed to the provider: the first worker must not send it. */
    @Test
    void aStaleWorkerCannotStart() {
        long id = message(Channel.SMS);
        Claim first = claim(id);
        CLOCK.advance(LEASE.plusSeconds(1));
        Claim second = claim(id);

        assertThat(outbox.start(first, CLOCK.instant())).isFalse();
        assertThat(row(id)).containsEntry("attempt_count", 0).containsEntry("last_error_code", null);
        assertThat(outbox.start(second, CLOCK.instant())).isTrue();
    }

    /**
     * Why the lease only has to cover the HTTP timeouts: if anything else makes it end too early, the message is not
     * received twice. Either it is not sent again, or the provider recognizes its key.
     */
    @ParameterizedTest
    @CsvSource({"false, 1, FAILED, SEND_INTERRUPTED_AMBIGUOUS", "true, 2, SENT,"})
    void aLeaseThatEndsTooEarlyCausesNoDuplicate(boolean deduplicates, int requests, String status, String code)
            throws Exception {
        NotificationDispatchTest.deduplicates = deduplicates;
        long id = message(Channel.SMS);
        AtomicReference<CompletableFuture<Void>> secondWorker = new AtomicReference<>();
        provider = notification -> {
            if (RECEIVED.size() == 1) {
                CLOCK.advance(LEASE.plusSeconds(1));
                // In its own thread, as in the application: to send again, it waits for the end of this call.
                secondWorker.set(CompletableFuture.runAsync(() -> dispatcher.dispatch(id)));
                await().atMost(Duration.ofSeconds(20)).until(() -> (int) row(id).get("attempt_count") == 2
                        || secondWorker.get().isDone());
            }
            return DeliveryResult.sent();
        };

        dispatcher.dispatch(id);
        secondWorker.get().get(20, TimeUnit.SECONDS);

        assertThat(RECEIVED).hasSize(requests).extracting(OfferNotification::idempotencyKey)
                .containsOnly(RECEIVED.getFirst().idempotencyKey()).doesNotContainNull();
        assertRow(id, status, requests, code);
    }

    /** The claim can wait for the database: what is checked next must not rely on the time before it. */
    @Test
    void theTimeIsReadAgainAfterTheClaim() {
        long id = message(Channel.SMS);
        Clock slowClaim = new Clock() {
            private int reads;

            @Override
            public Instant instant() {
                return reads++ == 0 ? NOW : OFFER_END;
            }

            @Override
            public ZoneId getZone() {
                return CLOCK.getZone();
            }

            @Override
            public Clock withZone(ZoneId zone) {
                throw new UnsupportedOperationException();
            }
        };

        new NotificationDispatcher(outbox, offers, links, gate, retry, notifications, backoff, alerts, slowClaim,
                transactions).dispatch(id);

        assertThat(RECEIVED).isEmpty();
        assertRow(id, "FAILED", 0, "OFFER_EXPIRED");
    }

    // The result cannot be written at once

    /**
     * The pool is exhausted during the call, and for longer than one wait for a connection. What became of the message is
     * known: it must not end as SEND_INTERRUPTED_AMBIGUOUS.
     */
    @ParameterizedTest
    @CsvSource({"RETRYABLE, PENDING, TWILIO_CONNECT_FAILED", "SENT, SENT,", "PERMANENT, FAILED, TWILIO_21211"})
    void theResultIsWrittenOnceAConnectionIsFree(Outcome outcome, String status, String code) throws Exception {
        long id = message(Channel.SMS);
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        List<Connection> taken = new CopyOnWriteArrayList<>();
        AtomicReference<CompletableFuture<Void>> last = new AtomicReference<>();
        provider = notification -> {
            take(taken, pool.getMaximumPoolSize() - 1);
            // The connection of this call, as soon as it is given back.
            last.set(CompletableFuture.runAsync(() -> take(taken, 1)));
            await().until(() -> pool.getHikariPoolMXBean().getThreadsAwaitingConnection() == 1);
            return new DeliveryResult(outcome, code, null);
        };
        NotificationOutbox afterThePoolIsExhausted = spy(AopTestUtils.<NotificationOutbox>getTargetObject(outbox));
        Answer<?> onceAllAreTaken = call -> {
            // Otherwise, the thread of the call could take its own connection back before the one that waits for it.
            await().atMost(Duration.ofSeconds(10)).until(() -> taken.size() >= pool.getMaximumPoolSize());
            return call.callRealMethod();
        };
        doAnswer(onceAllAreTaken).when(afterThePoolIsExhausted).sent(any(), anyInt(), any(), any());
        doAnswer(onceAllAreTaken).when(afterThePoolIsExhausted).failed(any(), anyInt(), any(), any());
        doAnswer(onceAllAreTaken).when(afterThePoolIsExhausted).retryAt(any(), anyInt(), any(), any(), any());
        CompletableFuture<Void> sending = CompletableFuture.runAsync(
                () -> dispatcher(afterThePoolIsExhausted).dispatch(id));
        try {
            await().atMost(Duration.ofSeconds(10)).until(() -> taken.size() == pool.getMaximumPoolSize());
            Thread.sleep(pool.getConnectionTimeout() + 1_000);
            assertThat(sending).isNotDone();
        } finally {
            for (Connection connection : taken) {
                connection.close();
            }
        }
        sending.get(20, TimeUnit.SECONDS);
        last.get().get(1, TimeUnit.SECONDS);

        assertRow(id, status, 1, code);
        // Not taken over at the end of the lease: sent again only if it did not leave.
        provider = notification -> DeliveryResult.sent();
        CLOCK.advance(LEASE.plusSeconds(1));
        outbox.findDue(CLOCK.instant(), 10).forEach(due -> dispatcher.dispatch(due.outboxId()));
        assertThat(RECEIVED).hasSize(outcome == Outcome.RETRYABLE ? 2 : 1);
        assertThat(row(id)).containsEntry("status", outcome == Outcome.PERMANENT ? "FAILED" : "SENT");
    }

    /** Another worker could have taken the row over: the result is no longer the business of this one. */
    @Test
    void theResultIsNotWrittenAgainAfterTheLease(CapturedOutput output) {
        long id = message(Channel.SMS);
        NotificationOutbox failing = spy(AopTestUtils.<NotificationOutbox>getTargetObject(outbox));
        List<Instant> writes = new CopyOnWriteArrayList<>();
        doAnswer(call -> {
            writes.add(CLOCK.instant());
            // Each wait for a connection takes a part of the lease.
            CLOCK.advance(Duration.ofSeconds(20));
            throw new CannotCreateTransactionException("x", new SQLTransientConnectionException("x"));
        }).when(failing).sent(any(), anyInt(), any(), any());

        assertThatThrownBy(() -> dispatcher(failing).dispatch(id)).isInstanceOf(CannotCreateTransactionException.class);

        assertThat(writes).containsExactly(NOW, NOW.plusSeconds(20), NOW.plusSeconds(40));
        assertRow(id, "PENDING", 1, "SEND_STARTED");
        assertThat(output).contains("NOTIFICATION_RESULT_NOT_RECORDED outboxId=" + id + " ");
    }

    /** The thread is needed for the other messages. */
    @Test
    void theResultIsOnlyWrittenAgainForAFewSeconds() {
        long id = message(Channel.SMS);
        NotificationOutbox failing = spy(AopTestUtils.<NotificationOutbox>getTargetObject(outbox));
        doThrow(new CannotCreateTransactionException("x")).when(failing).sent(any(), anyInt(), any(), any());
        long start = System.nanoTime();

        assertThatThrownBy(() -> dispatcher(failing).dispatch(id)).isInstanceOf(CannotCreateTransactionException.class);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isBetween(Duration.ofSeconds(8), Duration.ofSeconds(12));
    }

    /** Written or not, nobody knows: a second write would look like a lost claim, and hide the alert. */
    @Test
    void aWriteThatMayHaveSucceededIsNotRepeated() {
        long id = message(Channel.SMS);
        NotificationOutbox failing = spy(AopTestUtils.<NotificationOutbox>getTargetObject(outbox));
        doThrow(new DataAccessResourceFailureException("x")).when(failing).sent(any(), anyInt(), any(), any());

        assertThatThrownBy(() -> dispatcher(failing).dispatch(id)).isInstanceOf(DataAccessResourceFailureException.class);

        verify(failing).sent(any(), anyInt(), any(), any());
    }

    /** Spring wraps it when a transaction begins: it must still shut the application down. */
    @Test
    void anErrorWhileWritingTheResultIsNotSwallowed() {
        long id = message(Channel.SMS);
        Error error = new LinkageError("planted");
        NotificationOutbox failing = spy(AopTestUtils.<NotificationOutbox>getTargetObject(outbox));
        doThrow(new CannotCreateTransactionException("x", error)).when(failing).sent(any(), anyInt(), any(), any());

        assertThatThrownBy(() -> dispatcher(failing).dispatch(id)).isSameAs(error);

        verify(failing).sent(any(), anyInt(), any(), any());
    }

    private NotificationDispatcher dispatcher(NotificationOutbox outbox) {
        return new NotificationDispatcher(outbox, offers, links, gate, retry, notifications, backoff, alerts, CLOCK,
                transactions);
    }

    private void take(List<Connection> taken, int count) {
        try {
            for (int i = 0; i < count; i++) {
                taken.add(dataSource.getConnection());
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    // Sent again or not: the provider decides, not the channel

    @ParameterizedTest
    @CsvSource({"SMS, false", "EMAIL, false", "SMS, true", "EMAIL, true"})
    void anInterruptedMessageIsOnlySentAgainIfTheProviderDeduplicates(Channel channel, boolean deduplicates) {
        NotificationDispatchTest.deduplicates = deduplicates;
        long id = message(channel);
        outbox.start(claim(id), NOW);
        assertRow(id, "PENDING", 1, "SEND_STARTED");
        CLOCK.advance(LEASE.plusSeconds(1));

        dispatcher.dispatch(id);

        if (deduplicates) {
            assertThat(RECEIVED).hasSize(1);
            assertRow(id, "SENT", 2, null);
        } else {
            assertThat(RECEIVED).isEmpty();
            assertRow(id, "FAILED", 1, "SEND_INTERRUPTED_AMBIGUOUS");
            verify(alerts).recordFailure(channel, "SEND_INTERRUPTED_AMBIGUOUS");
        }
    }

    @ParameterizedTest
    @CsvSource({"SMS, false", "EMAIL, false", "SMS, true", "EMAIL, true"})
    void anUnexpectedErrorIsOnlyRetriedIfTheProviderDeduplicates(Channel channel, boolean deduplicates) {
        NotificationDispatchTest.deduplicates = deduplicates;
        long id = message(channel);
        provider = notification -> {
            throw new IllegalStateException("x");
        };

        dispatcher.dispatch(id);

        if (deduplicates) {
            assertRow(id, "PENDING", 1, "UNEXPECTED_ERROR");
        } else {
            assertRow(id, "FAILED", 1, "UNEXPECTED_ERROR_AMBIGUOUS");
            verify(alerts).recordFailure(channel, "UNEXPECTED_ERROR_AMBIGUOUS");
        }
    }

    @ParameterizedTest
    @EnumSource(Channel.class)
    void anAmbiguousAnswerIsAFailureThatIsAlerted(Channel channel, CapturedOutput output) {
        long id = message(channel);
        provider = notification -> DeliveryResult.ambiguous("TWILIO_HTTP_500_AMBIGUOUS");

        dispatcher.dispatch(id);

        assertRow(id, "FAILED", 1, "TWILIO_HTTP_500_AMBIGUOUS");
        assertThat(output.getOut().lines().filter(line -> line.contains("NOTIFICATION_DELIVERY_FAILED")))
                .singleElement().asString().contains("ERROR", "TWILIO_HTTP_500_AMBIGUOUS", "may have been delivered");
        verify(alerts).recordFailure(channel, "TWILIO_HTTP_500_AMBIGUOUS");
        verifyNoMoreInteractions(alerts);
    }

    // The end of the offer

    /** Nobody told the patient in time, whether the expiration task has already closed the offer or not. */
    @ParameterizedTest
    @CsvSource({"0, PENDING", "0, EXPIRED", "1, PENDING", "1, EXPIRED"})
    void anOfferThatExpiresBeforeAnyMessageLeavesIsAFailure(int attempts, OfferStatus status, CapturedOutput output) {
        long id = message(Channel.SMS);
        if (attempts == 1) {
            provider = notification -> DeliveryResult.retryable("TWILIO_HTTP_429");
            dispatcher.dispatch(id);
            assertRow(id, "PENDING", 1, "TWILIO_HTTP_429");
            RECEIVED.clear();
        }
        CLOCK.set(OFFER_END);
        jdbc.update("UPDATE slot_offers SET status = ?", status.name());

        dispatcher.dispatch(id);

        assertThat(RECEIVED).isEmpty();
        assertRow(id, "FAILED", attempts, "OFFER_EXPIRED");
        assertThat(output).contains("NOTIFICATION_DELIVERY_FAILED outboxId=" + id + " ")
                .doesNotContain("NOTIFICATION_CANCELLED");
        verify(alerts).recordFailure(Channel.SMS, "OFFER_EXPIRED");
    }

    /** The offer is over as well, but the message had become useless for another reason: nothing failed. */
    @ParameterizedTest
    @CsvSource({"slots, CLAIMED, PENDING, SLOT_NOT_OPEN", "slots, CLAIMED, SUPERSEDED, OFFER_NOT_PENDING",
            "slots, EXPIRED, PENDING, SLOT_NOT_OPEN", "slots, BOOKED, PENDING, SLOT_NOT_OPEN",
            // The patient left the waitlist, which closes their offers.
            "waitlist_entries, CANCELLED, EXPIRED, OFFER_NOT_PENDING"})
    void anExpiredOfferThatWasNoLongerWantedIsCancelled(String table, String status, OfferStatus offer, String code,
            CapturedOutput output) {
        long id = message(Channel.SMS);
        jdbc.update("UPDATE " + table + " SET status = ?", status);
        jdbc.update("UPDATE slot_offers SET status = ?", offer.name());
        CLOCK.set(OFFER_END);

        dispatcher.dispatch(id);

        assertThat(RECEIVED).isEmpty();
        assertRow(id, "CANCELLED", 0, code);
        assertThat(output).doesNotContain("NOTIFICATION_DELIVERY_FAILED");
        verify(alerts, never()).recordFailure(any(), any());
    }

    /** The last answer says more than the end of the offer: its code is kept. */
    @Test
    void aFailureWithoutTimeForAnotherAttemptIsAlerted(CapturedOutput output) {
        long id = message(Channel.SMS);
        CLOCK.set(OFFER_END.minusSeconds(20));
        provider = notification -> DeliveryResult.retryable("TWILIO_HTTP_429");

        dispatcher.dispatch(id);

        assertRow(id, "FAILED", 1, "TWILIO_HTTP_429");
        assertThat(output).contains("NOTIFICATION_DELIVERY_FAILED outboxId=" + id + " ");
        verify(alerts).recordFailure(Channel.SMS, "TWILIO_HTTP_429");
    }

    // The opt-outs

    /** The code must not say that the patient replied STOP to another clinic. Nothing to repair: no alert. */
    @ParameterizedTest
    @CsvSource({"true, SMS_UNAVAILABLE", "false, OPTED_OUT"})
    void anOptOutFromAnotherClinicHasItsOwnCode(boolean hidden, String code, CapturedOutput output) {
        long id = message(Channel.SMS);
        jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = created_at, sms_opt_out_hidden = ?", hidden);

        dispatcher.dispatch(id);

        assertThat(RECEIVED).isEmpty();
        assertRow(id, "CANCELLED", 0, code);
        assertThat(output).contains("NOTIFICATION_CANCELLED").doesNotContain("NOTIFICATION_DELIVERY_FAILED");
        verify(alerts, never()).recordFailure(any(), any());
    }

    /** The entry of the message has no opt-out of its own: it comes from another entry of the same phone. */
    @ParameterizedTest
    @CsvSource({"true, false, SMS_UNAVAILABLE", "true, true, SMS_UNAVAILABLE", "false, true, SMS_UNAVAILABLE",
            "false, false, OPTED_OUT"})
    void anOptOutOfAnotherEntryIsOnlyNamedInItsClinic(boolean otherClinic, boolean hidden, String code) {
        long id = message(Channel.SMS);
        WaitlistEntry own = entries.findAll().getFirst();
        Clinic clinic = own.getClinic();
        Service service = own.getService();
        if (otherClinic) {
            clinic = clinics.save(new Clinic("Clinique Laurier", "laurier", "admin@laurier.ca"));
            service = services.save(new Service(clinic, "Nettoyage dentaire", 30));
        }
        WaitlistEntry other = TestData.consentingEntry(
                clinic, service, "Marie", "marie@example.com", "(514) 555-0101", NotifyChannel.BOTH, NOW);
        other.optOutSms(NOW, hidden);
        entries.save(other);

        dispatcher.dispatch(id);

        assertThat(RECEIVED).isEmpty();
        assertRow(id, "CANCELLED", 0, code);
        verify(alerts, never()).recordFailure(any(), any());
    }

    /** Nobody was to tell this patient anything any more: the end of the offer is not a failure. */
    @ParameterizedTest
    @CsvSource({"SMS, PENDING, sms_opted_out_at = created_at, OPTED_OUT",
            "SMS, EXPIRED, sms_opted_out_at = created_at, OPTED_OUT",
            "SMS, PENDING, sms_consent_at = NULL, CONSENT_MISSING",
            "EMAIL, PENDING, email_unsubscribed_at = created_at, OPTED_OUT",
            "EMAIL, EXPIRED, email_unsubscribed_at = created_at, OPTED_OUT",
            "EMAIL, PENDING, email_consent_at = NULL, CONSENT_MISSING"})
    void anExpiredOfferOfAnUnsubscribedPatientIsCancelled(Channel channel, OfferStatus offer, String change,
            String code, CapturedOutput output) {
        long id = message(channel);
        jdbc.update("UPDATE waitlist_entries SET " + change);
        jdbc.update("UPDATE slot_offers SET status = ?", offer.name());
        CLOCK.set(OFFER_END);

        dispatcher.dispatch(id);

        assertThat(RECEIVED).isEmpty();
        assertRow(id, "CANCELLED", 0, code);
        assertThat(output).contains("NOTIFICATION_CANCELLED").doesNotContain("NOTIFICATION_DELIVERY_FAILED");
        verify(alerts, never()).recordFailure(any(), any());
    }

    // What changed while the message waited for its turn

    /** What is committed while another message to the same contact is being sent. */
    private enum Meanwhile {
        CLAIMED_BY_ANOTHER_PATIENT("OFFER_NOT_PENDING"), CLAIMED_BY_THE_PATIENT("OFFER_NOT_PENDING"),
        SLOT_NOT_OPEN("SLOT_NOT_OPEN"), SLOT_STARTED("SLOT_STARTED"), OFFER_DELETED("OFFER_NOT_FOUND"),
        OTHER_CLINIC("CLINIC_MISMATCH"), OFFER_EXPIRED("OFFER_EXPIRED"),
        /** The patient comes first: see anExpiredOfferOfAnUnsubscribedPatientIsCancelled. */
        OPTED_OUT_AND_SLOT_NOT_OPEN("OPTED_OUT"), OPTED_OUT_AND_OFFER_EXPIRED("OPTED_OUT");

        private final String code;

        Meanwhile(String code) {
            this.code = code;
        }
    }

    /**
     * Claim committed while waiting for the contact lock: the offer was still pending when the message was prepared, and
     * no longer is when its turn comes. Nothing may leave for a slot that is taken.
     */
    @ParameterizedTest
    @EnumSource(Meanwhile.class)
    void nothingLeavesIfTheOfferEndsWhileWaitingForTheContact(Meanwhile event, CapturedOutput output)
            throws Exception {
        for (Channel channel : Channel.values()) {
            data.clear();
            long id = message(channel);
            dispatchWhileTheContactIsBusy(id, channel, () -> happens(event));

            assertThat(RECEIVED).as(channel.name()).isEmpty();
            assertRow(id, "CANCELLED", 0, event.code);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sms_dispatches", Integer.class)).isZero();
        }
        if (event == Meanwhile.OFFER_EXPIRED) {
            // Nobody told the patient in time: cancelled, but not silently. What the alert says to look for.
            assertThat(output).contains("NOTIFICATION_DELIVERY_FAILED outboxId=");
            verify(alerts).recordFailure(Channel.SMS, "OFFER_EXPIRED");
            verify(alerts).recordFailure(Channel.EMAIL, "OFFER_EXPIRED");
        } else {
            assertThat(output).contains("NOTIFICATION_CANCELLED").doesNotContain("NOTIFICATION_DELIVERY_FAILED");
            verify(alerts, never()).recordFailure(any(), any());
        }
    }

    /** The control of the test above: waiting changes nothing by itself. */
    @ParameterizedTest
    @EnumSource(Channel.class)
    void aMessageThatIsStillWantedLeavesAfterWaitingForTheContact(Channel channel) throws Exception {
        long id = message(channel);

        dispatchWhileTheContactIsBusy(id, channel, () -> { });

        assertThat(RECEIVED).hasSize(1);
        assertRow(id, "SENT", 1, null);
    }

    private void dispatchWhileTheContactIsBusy(long id, Channel channel, Runnable meanwhile) throws Exception {
        WaitlistEntry entry = entries.findAll().getFirst();
        CountDownLatch busy = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<?> otherSending = CompletableFuture.runAsync(() -> optOuts.withoutConcurrentOptOut(
                channel.contact(), entry.getId(), entry.contact(channel.contact()), () -> {
                    busy.countDown();
                    awaitLatch(release);
                    return null;
                }));
        try {
            assertThat(busy.await(20, TimeUnit.SECONDS)).isTrue();
            CompletableFuture<Void> waiting = CompletableFuture.runAsync(() -> dispatcher.dispatch(id));
            // Its offer was checked a first time, and it is about to wait, or already waits.
            await().atMost(Duration.ofSeconds(20)).until(() -> (int) row(id).get("attempt_count") == 1);
            Thread.sleep(500);
            assertThat(waiting).isNotDone();
            assertThat(RECEIVED).isEmpty();

            CompletableFuture.runAsync(meanwhile).get(5, TimeUnit.SECONDS);

            release.countDown();
            waiting.get(20, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            otherSending.get(20, TimeUnit.SECONDS);
        }
    }

    private void happens(Meanwhile event) {
        switch (event) {
            case CLAIMED_BY_ANOTHER_PATIENT -> {
                Slot slot = offers.findForDelivery(offers.findAll().getFirst().getId()).orElseThrow().getSlot();
                claims.claim(data.offer(slot, "Paul", OfferStatus.PENDING, OFFER_END).getToken());
            }
            case CLAIMED_BY_THE_PATIENT -> claims.claim(offers.findAll().getFirst().getToken());
            case SLOT_NOT_OPEN -> jdbc.update("UPDATE slots SET status = 'CLAIMED'");
            case SLOT_STARTED -> jdbc.update("UPDATE slots SET starts_at = '2027-01-15 12:00:00'");
            case OFFER_DELETED -> jdbc.update("DELETE FROM slot_offers");
            case OTHER_CLINIC -> jdbc.update("UPDATE slots SET clinic_id = ?",
                    clinics.save(new Clinic("Clinique Laurier", "laurier", "admin@laurier.ca")).getId());
            case OFFER_EXPIRED -> jdbc.update("UPDATE slot_offers SET expires_at = '2027-01-15 12:00:00'");
            case OPTED_OUT_AND_SLOT_NOT_OPEN -> {
                optOutEverywhere();
                happens(Meanwhile.SLOT_NOT_OPEN);
            }
            case OPTED_OUT_AND_OFFER_EXPIRED -> {
                optOutEverywhere();
                happens(Meanwhile.OFFER_EXPIRED);
            }
        }
    }

    private void optOutEverywhere() {
        jdbc.update("UPDATE waitlist_entries SET sms_opted_out_at = created_at, email_unsubscribed_at = created_at");
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** One message of the outbox, for a patient who consented, about a slot that is open for longer than the offer. */
    private long message(Channel channel) {
        Slot slot = data.slot(SlotStatus.OPEN);
        SlotOffer offer = data.offer(slot, entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(),
                "Marie", "marie@example.com", "+15145550101", NotifyChannel.BOTH, NOW)), OfferStatus.PENDING, OFFER_END);
        return new TransactionTemplate(transactions).execute(status -> outbox.add(offer, channel, NOW)).outboxId();
    }

    private Claim claim(long id) {
        Instant now = CLOCK.instant();
        return outbox.claim(id, now, now.plus(LEASE)).orElseThrow();
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("SELECT * FROM notification_outbox WHERE id = ?", id);
    }

    private void assertRow(long id, String status, int attempts, String code) {
        assertThat(row(id)).containsEntry("status", status).containsEntry("attempt_count", attempts)
                .containsEntry("last_error_code", code);
    }
}
