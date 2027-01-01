package com.creneaulibre.backend.notification;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.consent.OptOutSource;
import com.creneaulibre.backend.domain.ChannelConsentStatus;
import com.creneaulibre.backend.domain.Clinic;
import com.creneaulibre.backend.domain.ContactChannel;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Service;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.repository.ClinicRepository;
import com.creneaulibre.backend.repository.ServiceRepository;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.service.AuditService;
import com.creneaulibre.backend.service.SlotClaimService;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import java.sql.Connection;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;

/**
 * An opt-out that arrives while the gate is checking the consent: one of the two waits for the other, in the real
 * database. Also, which dispatches of SMS are left once several attempts overlapped.
 */
@IntegrationTest
@Timeout(60)
class OptOutRaceTest {

    private static final String PHONE = "+15145550101";
    private static final String EMAIL = "marie@example.com";

    /** Long enough for the other thread to go as far as it can. A correct gate passes whatever its value. */
    private static final long HEAD_START_MS = 700;

    private interface Provider {
        DeliveryResult send(OfferNotification notification) throws Exception;
    }

    private static final List<OfferNotification> RECEIVED = new CopyOnWriteArrayList<>();
    private static volatile Provider provider;

    @TestBean
    private NotificationSender sender;

    static NotificationSender sender() {
        return notification -> {
            RECEIVED.add(notification);
            try {
                return provider.send(notification);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
    }

    @MockitoSpyBean
    private ContactOptOuts optOuts;

    @MockitoSpyBean
    private AuditService audit;

    @Autowired
    private ConsentGatedNotificationSender gate;

    @Autowired
    private SlotClaimService claims;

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

    @Autowired
    private DataSource dataSource;

    private final ExecutorService threads = Executors.newCachedThreadPool();

    @BeforeEach
    void clear() {
        data.clear();
        RECEIVED.clear();
        provider = notification -> DeliveryResult.sent();
    }

    @AfterEach
    void stop() {
        threads.shutdownNow();
        data.clear();
    }

    /** The opt-out has written its rows, and is committed while the gate is at work: the gate must wait, then see it. */
    @ParameterizedTest
    @EnumSource(Channel.class)
    void nothingLeavesAfterAnOptOutThatWasBeingCommitted(Channel channel) throws Exception {
        WaitlistEntry entry = marie(data.slot(SlotStatus.OPEN));
        // The clinic of the last SMS gets the audit event, where the opt-out is held.
        recordAnEarlierSms(entry);
        CountDownLatch written = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        doAnswer(call -> {
            Object result = call.callRealMethod();
            written.countDown();
            commit.await();
            return result;
        }).when(AopTestUtils.<AuditService>getUltimateTargetObject(audit))
                .recordAs(any(), any(), any(), any(), any(), any());
        Future<?> optOut = threads.submit(() -> optOut(channel, entry));
        assertThat(written.await(20, TimeUnit.SECONDS)).isTrue();

        Future<DeliveryResult> sending = threads.submit(() -> gate.send(notification(channel, entry), Optional::empty));
        waitAtMost(sending, HEAD_START_MS);
        commit.countDown();
        optOut.get(20, TimeUnit.SECONDS);

        assertThat(sending.get(20, TimeUnit.SECONDS)).isEqualTo(DeliveryResult.refused("OPTED_OUT"));
        assertThat(RECEIVED).isEmpty();
    }

    /**
     * The STOP arrives once the consent was read, and before the dispatch is recorded. It must not be committed in
     * between: it then comes after the SMS, and answers it.
     */
    @Test
    void aStopCannotBeCommittedBetweenTheConsentAndTheDispatch() throws Exception {
        WaitlistEntry entry = marie(data.slot(SlotStatus.OPEN));
        AtomicReference<Future<?>> stop = new AtomicReference<>();
        List<Boolean> committedBeforeTheDispatch = new CopyOnWriteArrayList<>();
        doAnswer(call -> {
            Object optedOut = call.callRealMethod();
            if (stop.get() == null) {
                stop.set(threads.submit(() -> optOut(Channel.SMS, entry)));
                waitAtMost(stop.get(), HEAD_START_MS);
            }
            return optedOut;
        }).when(optOuts).isOptedOut(any(), any(), anyString());
        doAnswer(call -> {
            committedBeforeTheDispatch.add(stop.get().isDone());
            return call.callRealMethod();
        }).when(optOuts).recordSmsDispatch(any());

        gate.send(notification(Channel.SMS, entry), Optional::empty);
        stop.get().get(20, TimeUnit.SECONDS);

        assertThat(committedBeforeTheDispatch).containsExactly(false);
        assertThat(RECEIVED).hasSize(1);
        assertThat(smsStatus(entry)).isEqualTo(ChannelConsentStatus.OPTED_OUT);
        assertThat(gate.send(notification(Channel.SMS, entry), Optional::empty).errorCode()).isEqualTo("OPTED_OUT");
        assertThat(RECEIVED).hasSize(1);
    }

    /** The same for an email, which records no dispatch: the unsubscription waits for the end of the check. */
    @Test
    void anUnsubscriptionCannotBeCommittedDuringTheCheck() throws Exception {
        WaitlistEntry entry = marie(data.slot(SlotStatus.OPEN));
        List<Boolean> committedDuringTheCheck = new CopyOnWriteArrayList<>();
        AtomicReference<Future<?>> unsubscription = new AtomicReference<>();
        doAnswer(call -> {
            Object optedOut = call.callRealMethod();
            unsubscription.set(threads.submit(() -> optOut(Channel.EMAIL, entry)));
            waitAtMost(unsubscription.get(), HEAD_START_MS);
            committedDuringTheCheck.add(unsubscription.get().isDone());
            return optedOut;
        }).when(optOuts).isOptedOut(any(), any(), anyString());

        gate.send(notification(Channel.EMAIL, entry), Optional::empty);
        unsubscription.get().get(20, TimeUnit.SECONDS);

        assertThat(committedDuringTheCheck).containsExactly(false);
    }

    /**
     * The check is over and the dispatch recorded, but the provider was not called yet. An opt-out that arrives then must
     * not be committed before the provider has answered: otherwise, the message would leave after it.
     */
    @ParameterizedTest
    @EnumSource(Channel.class)
    void anOptOutCannotBeCommittedBetweenTheCheckAndTheEndOfTheCall(Channel channel) throws Exception {
        WaitlistEntry entry = marie(data.slot(SlotStatus.OPEN));
        AtomicReference<Future<?>> optOut = new AtomicReference<>();
        List<Boolean> committed = new CopyOnWriteArrayList<>();
        // The last step before the provider: the record of the dispatch, or the check for an email.
        Answer<Object> optOutAfterwards = call -> {
            Object result = call.callRealMethod();
            if (optOut.get() == null) {
                optOut.set(threads.submit(() -> optOut(channel, entry)));
                waitAtMost(optOut.get(), HEAD_START_MS);
            }
            return result;
        };
        switch (channel) {
            case SMS -> doAnswer(optOutAfterwards).when(optOuts).recordSmsDispatch(any());
            case EMAIL -> doAnswer(optOutAfterwards).when(optOuts).isOptedOut(any(), any(), anyString());
        }
        provider = notification -> {
            committed.add(optOut.get().isDone());
            waitAtMost(optOut.get(), HEAD_START_MS);
            committed.add(optOut.get().isDone());
            return DeliveryResult.sent();
        };

        assertThat(gate.send(notification(channel, entry), Optional::empty)).isEqualTo(DeliveryResult.sent());
        optOut.get().get(20, TimeUnit.SECONDS);

        assertThat(committed).as("when the provider is called, then when it answers").containsExactly(false, false);
        assertThat(RECEIVED).hasSize(1);
        assertThat(entries.findById(entry.getId()).orElseThrow().consentStatus(channel.contact()))
                .isEqualTo(ChannelConsentStatus.OPTED_OUT);
        assertThat(gate.send(notification(channel, entry), Optional::empty)).isEqualTo(DeliveryResult.refused("OPTED_OUT"));
        assertThat(RECEIVED).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(Channel.class)
    void anOptOutCommittedBeforeTheCheckPreventsTheSending(Channel channel) {
        WaitlistEntry entry = marie(data.slot(SlotStatus.OPEN));
        recordAnEarlierSms(entry);
        List<Long> before = dispatches();
        optOut(channel, entry);

        assertThat(gate.send(notification(channel, entry), Optional::empty)).isEqualTo(DeliveryResult.refused("OPTED_OUT"));

        assertThat(RECEIVED).isEmpty();
        assertThat(dispatches()).isEqualTo(before);
    }

    /** The application can stop during the call: the dispatch is already committed, and a STOP will find it. */
    @Test
    void theDispatchIsCommittedBeforeTheCall() {
        WaitlistEntry entry = marie(data.slot(SlotStatus.OPEN));
        List<Integer> duringTheCall = new CopyOnWriteArrayList<>();
        provider = notification -> {
            // From another connection.
            duringTheCall.add(threads.submit(() -> jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sms_dispatches WHERE waitlist_entry_id = ? AND sent_at <= ?", Integer.class,
                    entry.getId(), LocalDateTime.ofInstant(NOW, ZoneOffset.UTC))).get(20, TimeUnit.SECONDS));
            throw new IllegalStateException("stopped");
        };

        assertThatThrownBy(() -> gate.send(notification(Channel.SMS, entry), Optional::empty)).hasMessage("stopped");

        assertThat(duringTheCall).containsExactly(1);
        optOut(Channel.SMS, entry);
        assertThat(smsStatus(entry)).isEqualTo(ChannelConsentStatus.OPTED_OUT);
    }

    /** Two clinics, one phone: a message that waits for its turn did not leave, and the STOP does not answer it. */
    @Test
    void aStopDoesNotAnswerAnSmsThatStillWaits() throws Exception {
        WaitlistEntry received = marie(data.slot(SlotStatus.OPEN));
        WaitlistEntry waiting = marieInAnotherClinic();
        gate.send(notification(Channel.SMS, received), Optional::empty);
        CountDownLatch reserved = new CountDownLatch(1);
        CountDownLatch stopped = new CountDownLatch(1);
        doAnswer(call -> {
            Object dispatch = call.callRealMethod();
            reserved.countDown();
            stopped.await();
            return dispatch;
        }).when(optOuts).reserveSmsDispatch(any());
        Future<DeliveryResult> sending = threads.submit(() -> gate.send(notification(Channel.SMS, waiting), Optional::empty));
        assertThat(reserved.await(20, TimeUnit.SECONDS)).isTrue();

        optOut(Channel.SMS, received);
        stopped.countDown();

        assertThat(sending.get(20, TimeUnit.SECONDS)).isEqualTo(DeliveryResult.refused("SMS_UNAVAILABLE"));
        assertThat(RECEIVED).hasSize(1);
        assertThat(smsStatus(received)).isEqualTo(ChannelConsentStatus.OPTED_OUT);
        assertThat(smsStatus(waiting)).isEqualTo(ChannelConsentStatus.UNAVAILABLE);
        assertThat(dispatches()).hasSize(1);
    }

    /**
     * All the connections of the pool are taken while opt-outs wait for a message, and more threads wait for one. The
     * message must still leave at once. The opt-outs no longer take these connections themselves (OptOutWaitTest), so the
     * test does.
     */
    @Test
    void optOutsThatTakeAllTheConnectionsDoNotBlockTheMessageTheyWaitFor() throws Exception {
        WaitlistEntry entry = marie(data.slot(SlotStatus.OPEN));
        HikariPoolMXBean pool = dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean();
        int size = dataSource.unwrap(HikariDataSource.class).getMaximumPoolSize();
        List<Future<?>> stops = new ArrayList<>();
        List<Connection> taken = new ArrayList<>();
        AtomicLong exhausted = new AtomicLong();
        AtomicLong called = new AtomicLong();
        AtomicLong settled = new AtomicLong();
        doAnswer(call -> {
            if (stops.isEmpty()) {
                // The locks are held, and nothing was read yet. All but the connection of this sending.
                for (int i = 1; i < size; i++) {
                    taken.add(dataSource.getConnection());
                }
                for (int i = 0; i < size + 5; i++) {
                    stops.add(threads.submit(() -> optOut(Channel.SMS, entry)));
                }
                long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while ((pool.getActiveConnections() < size || pool.getThreadsAwaitingConnection() == 0)
                        && System.nanoTime() < limit) {
                    Thread.sleep(10);
                }
                assertThat(pool.getActiveConnections()).isEqualTo(size);
                exhausted.set(System.nanoTime());
            }
            return call.callRealMethod();
        }).when(optOuts).isOptedOut(any(), any(), anyString());
        provider = notification -> {
            called.set(System.nanoTime());
            // Its dispatch has to be undone under the locks as well.
            return DeliveryResult.retryable("TWILIO_HTTP_429");
        };

        DeliveryResult result = gate.send(notification(Channel.SMS, entry), Optional::empty);
        settled.set(System.nanoTime());
        for (Connection connection : taken) {
            connection.close();
        }

        assertThat(result).isEqualTo(DeliveryResult.retryable("TWILIO_HTTP_429"));
        assertThat(Duration.ofNanos(settled.get() - exhausted.get())).isLessThan(Duration.ofSeconds(3));
        assertThat(called.get()).isPositive();
        for (Future<?> stop : stops) {
            stop.get(30, TimeUnit.SECONDS);
        }
        assertThat(dispatches()).isEmpty();
    }

    /** As many calls at once as the executor has threads: none keeps a connection that another one needs. */
    @Test
    void allTheThreadsCanBeInACallAtOnce() throws Exception {
        Slot slot = data.slot(SlotStatus.OPEN);
        CyclicBarrier allInACall = new CyclicBarrier(NotificationConfig.MAX_POOL_SIZE);
        provider = notification -> {
            allInACall.await(10, TimeUnit.SECONDS);
            return DeliveryResult.sent();
        };
        List<Future<DeliveryResult>> sendings = new ArrayList<>();
        for (int i = 0; i < NotificationConfig.MAX_POOL_SIZE; i++) {
            String phone = "+1514555011" + i;
            WaitlistEntry entry = entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), "Marie",
                    EMAIL, phone, NotifyChannel.SMS, NOW));
            sendings.add(threads.submit(() -> gate.send(notification(Channel.SMS, entry, phone), Optional::empty)));
        }

        for (Future<DeliveryResult> sending : sendings) {
            assertThat(sending.get(20, TimeUnit.SECONDS)).isEqualTo(DeliveryResult.sent());
        }
    }

    /** For example after a lock wait timeout. */
    @ParameterizedTest
    @EnumSource(Channel.class)
    void nothingLeavesWithoutTheLocks(Channel channel) {
        WaitlistEntry entry = marie(data.slot(SlotStatus.OPEN));
        doThrow(new CannotAcquireLockException("timeout")).when(optOuts)
                .withoutConcurrentOptOut(any(), any(), anyString(), any());

        assertThat(gate.send(notification(channel, entry), Optional::empty)).isEqualTo(DeliveryResult.retryable("CONSENT_NOT_READ"));

        assertThat(RECEIVED).isEmpty();
        assertThat(dispatches()).isEmpty();
    }

    @Test
    void anErrorWhileLockingIsNotSwallowed() {
        WaitlistEntry entry = marie(data.slot(SlotStatus.OPEN));
        Error error = new LinkageError("planted");
        doThrow(error).when(optOuts).withoutConcurrentOptOut(any(), any(), anyString(), any());

        assertThatThrownBy(() -> gate.send(notification(Channel.SMS, entry), Optional::empty)).isSameAs(error);

        assertThat(RECEIVED).isEmpty();
    }

    /** Whatever ends the call, including an Error, the patient can opt out right after it. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theLocksAreReleasedWhenTheCallFails(boolean error) throws Exception {
        WaitlistEntry entry = marie(data.slot(SlotStatus.OPEN));
        provider = notification -> {
            if (error) {
                throw new LinkageError("planted");
            }
            throw new IllegalStateException("planted");
        };
        assertThatThrownBy(() -> gate.send(notification(Channel.SMS, entry), Optional::empty)).hasMessage("planted");

        threads.submit(() -> optOut(Channel.SMS, entry)).get(5, TimeUnit.SECONDS);

        assertThat(smsStatus(entry)).isEqualTo(ChannelConsentStatus.OPTED_OUT);
    }

    /**
     * The gate only locks the contact, the STOP the contact then its entries, and the claim its slot, its offers, then the
     * entries. ContactLockTest checks this order; here, all of them run at once.
     */
    @RepeatedTest(5)
    void sendingStopsAndClaimsDoNotDeadlock() throws Exception {
        Slot slot = data.slot(SlotStatus.OPEN);
        List<WaitlistEntry> sameContact = new ArrayList<>();
        List<SlotOffer> offers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            sameContact.add(marie(slot));
            offers.add(data.offer(slot, sameContact.get(i), OfferStatus.PENDING, NOW.plusSeconds(900)));
        }
        List<Future<DeliveryResult>> sendings = new ArrayList<>();
        CyclicBarrier start = new CyclicBarrier(12);
        for (WaitlistEntry entry : sameContact) {
            for (Channel channel : Channel.values()) {
                sendings.add(threads.submit(() -> {
                    start.await();
                    return gate.send(notification(channel, entry), Optional::empty);
                }));
            }
        }
        Future<?> stop = threads.submit(() -> {
            start.await();
            return optOut(Channel.SMS, sameContact.get(0));
        });
        Future<?> unsubscription = threads.submit(() -> {
            start.await();
            return optOut(Channel.EMAIL, sameContact.get(3));
        });
        Future<?> claim = threads.submit(() -> {
            start.await();
            return claims.claim(offers.get(2).getToken());
        });
        start.await();

        for (Future<DeliveryResult> sending : sendings) {
            DeliveryResult result = sending.get(30, TimeUnit.SECONDS);
            assertThat(result).isIn(DeliveryResult.sent(), DeliveryResult.refused("OPTED_OUT"),
                    DeliveryResult.refused("SMS_UNAVAILABLE"));
        }
        stop.get(30, TimeUnit.SECONDS);
        unsubscription.get(30, TimeUnit.SECONDS);
        claim.get(30, TimeUnit.SECONDS);
        RECEIVED.clear();
        for (WaitlistEntry entry : sameContact) {
            for (Channel channel : Channel.values()) {
                gate.send(notification(channel, entry), Optional::empty);
            }
        }
        assertThat(RECEIVED).isEmpty();
    }

    /**
     * The patient received a first SMS. Two others, about other slots, are then sent at the same time, and both fail:
     * the STOP still answers the first one.
     */
    @Test
    void failedAttemptsThatOverlapLeaveTheSmsThatWasReceived() throws Exception {
        WaitlistEntry entry = marie(data.slot(SlotStatus.OPEN));
        gate.send(notification(Channel.SMS, entry), Optional::empty);
        long received = dispatches().getFirst();
        AtomicReference<Future<?>> overlapping = new AtomicReference<>();
        provider = first -> {
            provider = second -> DeliveryResult.retryable("TWILIO_HTTP_429");
            // In its own thread, as in the application: it waits for the end of this call.
            overlapping.set(threads.submit(() -> gate.send(notification(Channel.SMS, entry), Optional::empty)));
            waitAtMost(overlapping.get(), HEAD_START_MS);
            return DeliveryResult.retryable("TWILIO_HTTP_429");
        };

        gate.send(notification(Channel.SMS, entry), Optional::empty);
        overlapping.get().get(20, TimeUnit.SECONDS);

        assertThat(RECEIVED).hasSize(3);
        assertThat(dispatches()).containsExactly(received);
        optOut(Channel.SMS, entry);
        assertThat(smsStatus(entry)).isEqualTo(ChannelConsentStatus.OPTED_OUT);
    }

    /** What was sent before the last SMS that left is useless, so the table does not grow with each message. */
    @ParameterizedTest
    @EnumSource(value = DeliveryResult.Outcome.class, names = {"SENT", "AMBIGUOUS"})
    void onlyTheLastSmsThatMayHaveLeftIsKept(DeliveryResult.Outcome outcome) {
        Slot slot = data.slot(SlotStatus.OPEN);
        WaitlistEntry entry = marie(slot);
        WaitlistEntry other = marie(slot);
        gate.send(notification(Channel.SMS, other), Optional::empty);
        long ofTheOther = dispatches().getFirst();
        provider = notification -> new DeliveryResult(outcome, outcome.name(), null);
        for (int i = 0; i < 3; i++) {
            gate.send(notification(Channel.SMS, entry), Optional::empty);
        }

        assertThat(dispatches()).hasSize(2).startsWith(ofTheOther);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sms_dispatches WHERE waitlist_entry_id = ?",
                Integer.class, entry.getId())).isEqualTo(1);
    }

    private List<Long> dispatches() {
        return jdbc.queryForList("SELECT id FROM sms_dispatches ORDER BY id", Long.class);
    }

    private WaitlistEntry marie(Slot slot) {
        return entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), "Marie", EMAIL, PHONE,
                NotifyChannel.BOTH, NOW));
    }

    private WaitlistEntry marieInAnotherClinic() {
        Clinic clinic = clinics.save(new Clinic("Clinique Laurier", "laurier", "admin@laurier.ca"));
        Service service = services.save(new Service(clinic, "Nettoyage dentaire", 30));
        return entries.save(TestData.consentingEntry(
                clinic, service, "Marie", EMAIL, PHONE, NotifyChannel.BOTH, NOW));
    }

    private void recordAnEarlierSms(WaitlistEntry entry) {
        jdbc.update("INSERT INTO sms_dispatches (waitlist_entry_id, sent_at) VALUES (?, '2027-01-15 11:00:00')",
                entry.getId());
    }

    private Void optOut(Channel channel, WaitlistEntry entry) {
        switch (channel) {
            case SMS -> optOuts.optOutSms(PHONE, OptOutSource.TWILIO_WEBHOOK);
            case EMAIL -> optOuts.unsubscribeEmailOf(entry.getId(), entry.getClinic().getId(), EMAIL);
        }
        return null;
    }

    private ChannelConsentStatus smsStatus(WaitlistEntry entry) {
        return entries.findById(entry.getId()).orElseThrow().consentStatus(ContactChannel.SMS);
    }

    private static void waitAtMost(Future<?> future, long millis) throws InterruptedException, ExecutionException {
        try {
            future.get(millis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            // Expected from a thread that waits for a lock.
        }
    }

    private static OfferNotification notification(Channel channel, WaitlistEntry entry) {
        return notification(channel, entry, channel == Channel.EMAIL ? EMAIL : PHONE);
    }

    private static OfferNotification notification(Channel channel, WaitlistEntry entry, String recipient) {
        boolean email = channel == Channel.EMAIL;
        return new OfferNotification(channel, recipient, "http://localhost:3000/claim/abc", "Marie",
                "Clinique Rosemont", "Nettoyage", NOW.plusSeconds(3600), NOW.plusSeconds(1800), entry.getId(),
                email ? "http://localhost:3000/unsubscribe/def" : null,
                email ? "http://localhost:8080/api/public/unsubscribe/def" : null);
    }
}
