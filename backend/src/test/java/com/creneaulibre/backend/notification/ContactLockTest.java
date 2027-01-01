package com.creneaulibre.backend.notification;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.consent.InboundOptOut.Type;
import com.creneaulibre.backend.consent.InboundOptOuts;
import com.creneaulibre.backend.consent.OptOutDeadline;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotOffer;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import com.creneaulibre.backend.service.SlotClaimService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Guard of the order of the locks, observed from the outside in the real database. No deadlock is possible as long as:
 * <ul>
 * <li>a sending only holds the lock of its contact (its stripe in contact_send_locks);
 * <li>applying an opt-out takes the lock of the contact, then the entries by increasing id; receiving it takes none;
 * <li>a claim takes the slot, the offers, then the entries, and never the lock of a contact.
 * </ul>
 */
@IntegrationTest
@Timeout(60)
class ContactLockTest {

    private static final String PHONE = "+15145550101";
    private static final String EMAIL = "marie@example.com";
    private static final String PHONE_AS_TYPED = "(514) 555-0101";
    private static final String EMAIL_AS_TYPED = " Marie@Example.com ";
    private static final int STRIPES = 4096;

    private static volatile Supplier<DeliveryResult> provider;

    @TestBean
    private NotificationSender sender;

    static NotificationSender sender() {
        return notification -> provider.get();
    }

    /** All that changes the opt-outs of a contact. */
    private enum Change { STOP, START, UNSUBSCRIBE }

    @Autowired
    private ContactOptOuts optOuts;

    @Autowired
    private InboundOptOuts inbox;

    @Autowired
    private OptOutInboxJob inboxJob;

    @Autowired
    private NotificationDispatcher dispatcher;

    @Autowired
    private NotificationOutbox outbox;

    @Autowired
    private SlotClaimService claims;

    @Autowired
    private TestData data;

    @Autowired
    private WaitlistEntryRepository entries;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    private final ExecutorService threads = Executors.newCachedThreadPool();
    private Slot slot;
    private List<WaitlistEntry> sameContact;

    @BeforeEach
    void createEntries() {
        data.clear();
        provider = DeliveryResult::sent;
        slot = data.slot(SlotStatus.OPEN);
        sameContact = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            sameContact.add(entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), "Marie", EMAIL,
                    PHONE, NotifyChannel.BOTH, NOW)));
        }
    }

    @AfterEach
    void stop() {
        threads.shutdownNow();
        data.clear();
    }

    /** While it waits for the contact, an opt-out holds no entry: a claim never waits for a sending through it. */
    @ParameterizedTest
    @EnumSource(Change.class)
    void anOptOutTakesTheContactBeforeTheEntries(Change change) throws Exception {
        try (Held contact = holdStripe(stripeOf(change))) {
            Future<?> optOut = threads.submit(() -> apply(change));
            Thread.sleep(700);

            assertThat(optOut).isNotDone();
            assertThat(freeEntries()).isEqualTo(ids());
            contact.close();
            optOut.get(20, TimeUnit.SECONDS);
        }
    }

    /** Blocked by the second entry, it holds the contact and the first one, not the third one. */
    @ParameterizedTest
    @EnumSource(Change.class)
    void anOptOutLocksTheEntriesByIncreasingId(Change change) throws Exception {
        List<Long> ids = ids();
        try (Held second = hold("SELECT id FROM waitlist_entries WHERE id = ? FOR UPDATE", ids.get(1))) {
            Future<?> optOut = threads.submit(() -> apply(change));

            await().atMost(Duration.ofSeconds(8)).until(() -> !freeEntries().contains(ids.get(0)));
            assertThat(lockedStripes()).containsExactly(stripeOf(change));
            assertThat(freeEntries()).containsExactly(ids.get(2));
            assertThat(optOut).isNotDone();
            second.close();
            optOut.get(20, TimeUnit.SECONDS);
        }
    }

    /**
     * The query that all of them share, claims included. H2 locks in the order of its scan, whatever the ORDER BY, and so
     * hides from the test above a change that MySQL would show.
     */
    @Test
    void theEntriesAreAlwaysAskedByIncreasingId() {
        List<Long> locked = readCommitted().execute(status -> entries.findAllByIdForUpdate(ids().reversed()).stream()
                .map(WaitlistEntry::getId).toList());

        assertThat(locked).isEqualTo(ids()).isSorted();
    }

    /** What the claims and the cancellations need is free during the call, and the sending needs none of it. */
    @ParameterizedTest
    @EnumSource(Channel.class)
    void aSendingOnlyHoldsTheLockOfItsContact(Channel channel) throws Exception {
        SlotOffer offer = data.offer(slot, sameContact.get(0), OfferStatus.PENDING, NOW.plusSeconds(900));
        long id = new TransactionTemplate(transactions).execute(status -> outbox.add(offer, channel, NOW)).outboxId();
        List<List<?>> free = new CopyOnWriteArrayList<>();
        List<Held> held = new CopyOnWriteArrayList<>();
        provider = () -> {
            free.addAll(onAnotherThread(() -> List.of(lockedStripes(), freeEntries(),
                    free("SELECT id FROM slots", Long.class), free("SELECT id FROM slot_offers", Long.class))));
            // As in a claim. The dispatch of the SMS still has to be settled under the lock of the contact.
            held.add(hold("SELECT id FROM slots FOR UPDATE"));
            held.add(hold("SELECT id FROM slot_offers FOR UPDATE"));
            held.add(hold("SELECT id FROM waitlist_entries FOR UPDATE"));
            return DeliveryResult.retryable("TWILIO_HTTP_429");
        };

        try {
            threads.submit(() -> dispatcher.dispatch(id)).get(5, TimeUnit.SECONDS);
        } finally {
            held.forEach(Held::close);
        }

        assertThat(free).containsExactly(
                List.of(channel == Channel.SMS ? stripeOf(Change.STOP) : stripeOf(Change.UNSUBSCRIBE)), ids(),
                List.of(slot.getId()), List.of(offer.getId()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sms_dispatches", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT last_error_code FROM notification_outbox", String.class))
                .isEqualTo("TWILIO_HTTP_429");
    }

    /** The opt-outs of this class are spelled like this too: both sides must normalize before they choose the lock. */
    @ParameterizedTest
    @EnumSource(Channel.class)
    void aSendingTakesTheSameLockWhateverTheSpelling(Channel channel) {
        List<Integer> locked = optOuts.withoutConcurrentOptOut(channel.contact(), sameContact.get(0).getId(),
                channel == Channel.SMS ? PHONE_AS_TYPED : EMAIL_AS_TYPED, () -> onAnotherThread(this::lockedStripes));

        assertThat(locked).containsExactly(stripeOf(channel == Channel.SMS ? Change.STOP : Change.UNSUBSCRIBE));
    }

    @Test
    void aClaimNeverWaitsForTheLockOfAContact() throws Exception {
        SlotOffer offer = data.offer(slot, sameContact.get(0), OfferStatus.PENDING, NOW.plusSeconds(900));
        try (Held contacts = hold("SELECT stripe FROM contact_send_locks FOR UPDATE")) {
            threads.submit(() -> claims.claim(offer.getToken())).get(1, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT status FROM slots", String.class)).isEqualTo("CLAIMED");
    }

    @RepeatedTest(5)
    void theUsersOfAContactGoOneAfterTheOther() throws Exception {
        int users = 10;
        CyclicBarrier start = new CyclicBarrier(users);
        List<Integer> inside = new CopyOnWriteArrayList<>();
        List<Integer> together = new CopyOnWriteArrayList<>();
        List<Future<?>> all = new ArrayList<>();
        for (int i = 0; i < users; i++) {
            int user = i;
            all.add(threads.submit(() -> {
                start.await();
                return optOuts.withoutConcurrentOptOut(Channel.SMS.contact(), sameContact.get(user % 3).getId(),
                        // The same number, whatever its spelling.
                        user % 2 == 0 ? PHONE : PHONE_AS_TYPED, () -> {
                            inside.add(user);
                            together.add(inside.size());
                            inside.remove((Object) user);
                            return null;
                        });
            }));
        }
        for (Future<?> user : all) {
            user.get(20, TimeUnit.SECONDS);
        }

        assertThat(together).hasSize(users).containsOnly(1);
    }

    /** Two contacts can share a stripe: one waits for the other, and nothing else changes for either of them. */
    @Test
    void aCollisionOnlyMakesTheOtherContactWait() throws Exception {
        String otherPhone = phoneWithTheSameStripe();
        WaitlistEntry other = entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), "Paul",
                "paul@example.com", otherPhone, NotifyChannel.SMS, NOW));
        SlotOffer offer = data.offer(slot, sameContact.get(0), OfferStatus.PENDING, NOW.plusSeconds(900));
        long id = new TransactionTemplate(transactions).execute(status -> outbox.add(offer, Channel.SMS, NOW)).outboxId();
        CountDownLatch called = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        provider = () -> {
            called.countDown();
            awaitQuietly(answer);
            return DeliveryResult.sent();
        };
        Future<?> sending = threads.submit(() -> dispatcher.dispatch(id));
        assertThat(called.await(10, TimeUnit.SECONDS)).isTrue();

        Future<?> stop = threads.submit(() -> {
            inbox.recordSms(Type.STOP, otherPhone, null);
            return applyAll();
        });
        Thread.sleep(700);
        assertThat(stop).isNotDone();
        assertThat(freeEntries()).hasSize(4);
        answer.countDown();

        stop.get(20, TimeUnit.SECONDS);
        sending.get(20, TimeUnit.SECONDS);
        assertThat(jdbc.queryForObject("SELECT status FROM notification_outbox", String.class)).isEqualTo("SENT");
        assertThat(jdbc.queryForList("SELECT id FROM waitlist_entries WHERE sms_opted_out_at IS NOT NULL", Long.class))
                .containsExactly(other.getId());
    }

    /** The table holds the same rows for ever, and so nothing about the patients, not even how many they are. */
    @Test
    void neitherTheMessagesNorTheOptOutsChangeTheRows() throws Exception {
        SlotOffer offer = data.offer(slot, sameContact.get(0), OfferStatus.PENDING, NOW.plusSeconds(900));
        for (Channel channel : Channel.values()) {
            long id = new TransactionTemplate(transactions).execute(status -> outbox.add(offer, channel, NOW)).outboxId();
            dispatcher.dispatch(id);
        }
        assertThat(jdbc.queryForList("SELECT status FROM notification_outbox", String.class))
                .containsExactly("SENT", "SENT");
        for (Change change : Change.values()) {
            apply(change);
        }
        apply(Change.STOP);
        inbox.recordSms(Type.STOP, "+15145559999", null);
        applyAll();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM waitlist_entries WHERE sms_opted_out_at IS NOT NULL "
                + "AND email_unsubscribed_at IS NOT NULL", Integer.class)).isEqualTo(3);

        assertThat(stripes()).isEqualTo(IntStream.range(0, STRIPES).boxed().toList());
    }

    /**
     * The request needs none of the locks, whoever sends it, so a patient whose messages follow each other cannot be kept
     * waiting. The task that applies it does not wait for the contact either: it goes on with the others.
     */
    @Test
    void receivingAnOptOutWaitsForNobody() throws Exception {
        try (Held stripes = hold("SELECT stripe FROM contact_send_locks FOR UPDATE");
                Held rows = hold("SELECT id FROM waitlist_entries FOR UPDATE");
                Held clinics = hold("SELECT id FROM clinics FOR UPDATE")) {
            for (Change change : Change.values()) {
                threads.submit(() -> receive(change)).get(1, TimeUnit.SECONDS);
            }
            threads.submit(() -> inbox.recordSms(Type.STOP, "+15145559999", null)).get(1, TimeUnit.SECONDS);
            threads.submit(() -> inboxJob.applyDue()).get(1, TimeUnit.SECONDS);
            assertThat(inboxSize()).isEqualTo(4);
        }
        applyAll();
    }

    /** From the request to the entries. */
    private Void apply(Change change) throws InterruptedException {
        receive(change);
        return applyAll();
    }

    private void receive(Change change) {
        switch (change) {
            case STOP -> inbox.recordSms(Type.STOP, PHONE_AS_TYPED, null);
            case START -> inbox.recordSms(Type.START, PHONE_AS_TYPED, null);
            case UNSUBSCRIBE -> inbox.recordUnsubscription(sameContact.get(0).getId(), slot.getClinic().getId(),
                    EMAIL_AS_TYPED, OptOutDeadline.start());
        }
    }

    /** As the scheduler does, until nothing is left. */
    private Void applyAll() throws InterruptedException {
        long start = System.nanoTime();
        while (inboxSize() > 0) {
            assertThat(System.nanoTime() - start).as("nanoseconds to apply the opt-outs").isLessThan(10_000_000_000L);
            inboxJob.applyDue();
            Thread.sleep(20);
        }
        return null;
    }

    private int inboxSize() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM inbound_opt_outs", Integer.class);
    }

    private int stripeOf(Change change) {
        return stripeOf(change == Change.UNSUBSCRIBE ? "EMAIL:" + slot.getClinic().getId() + ":" + EMAIL : "SMS:" + PHONE);
    }

    /** Computed here again, so that it cannot change unnoticed: two versions would not exclude each other. */
    private static int stripeOf(String key) {
        try {
            String hash = HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
            return (int) (Long.parseLong(hash.substring(0, 8), 16) % STRIPES);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String phoneWithTheSameStripe() {
        return IntStream.range(0, 100_000).mapToObj(i -> "+143855%05d".formatted(i))
                .filter(phone -> stripeOf("SMS:" + phone) == stripeOf("SMS:" + PHONE)).findFirst().orElseThrow();
    }

    private Held holdStripe(int stripe) {
        return hold("SELECT stripe FROM contact_send_locks WHERE stripe = ? FOR UPDATE", stripe);
    }

    private List<Integer> stripes() {
        return jdbc.queryForList("SELECT stripe FROM contact_send_locks ORDER BY stripe", Integer.class);
    }

    private List<Integer> lockedStripes() {
        List<Integer> locked = new ArrayList<>(stripes());
        locked.removeAll(new HashSet<>(free("SELECT stripe FROM contact_send_locks", Integer.class)));
        return locked;
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private List<Long> ids() {
        return sameContact.stream().map(WaitlistEntry::getId).toList();
    }

    private List<Long> freeEntries() {
        return free("SELECT id FROM waitlist_entries", Long.class);
    }

    /** The rows that nobody has locked. */
    private <T> List<T> free(String select, Class<T> type) {
        return readCommitted().execute(status -> jdbc.queryForList(select + " FOR UPDATE SKIP LOCKED", type)
                .stream().sorted().toList());
    }

    private TransactionTemplate readCommitted() {
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transaction;
    }

    private <T> T onAnotherThread(Supplier<T> work) {
        try {
            return threads.submit(work::get).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Locks of another transaction, until it is closed. */
    private final class Held implements AutoCloseable {

        private final CountDownLatch release = new CountDownLatch(1);
        private Future<?> transaction;

        @Override
        public void close() {
            release.countDown();
            try {
                transaction.get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private Held hold(String select, Object... values) {
        Held held = new Held();
        CountDownLatch locked = new CountDownLatch(1);
        held.transaction = threads.submit(() -> readCommitted().execute(status -> {
            jdbc.queryForList(select, values);
            locked.countDown();
            try {
                held.release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Optional.empty();
        }));
        try {
            assertThat(locked.await(10, TimeUnit.SECONDS)).as("locked: " + select).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return held;
    }
}
