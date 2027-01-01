package com.creneaulibre.backend.notification;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.consent.ContactOptOuts;
import com.creneaulibre.backend.consent.OptOutSource;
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
 * <li>a sending only holds the lock of its contact (contact_send_locks);
 * <li>an opt-out takes the lock of the contact, then the entries by increasing id;
 * <li>a claim takes the slot, the offers, then the entries, and never the lock of a contact.
 * </ul>
 */
@IntegrationTest
@Timeout(60)
class ContactLockTest {

    private static final String PHONE = "+15145550101";
    private static final String EMAIL = "marie@example.com";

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
        createLock(hashOf(change));
        try (Held contact = hold("SELECT contact_hash FROM contact_send_locks WHERE contact_hash = ? FOR UPDATE",
                hashOf(change))) {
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
        createLock(hashOf(change));
        List<Long> ids = ids();
        try (Held second = hold("SELECT id FROM waitlist_entries WHERE id = ? FOR UPDATE", ids.get(1))) {
            Future<?> optOut = threads.submit(() -> apply(change));

            await().atMost(Duration.ofSeconds(8)).until(() -> !freeEntries().contains(ids.get(0)));
            assertThat(freeContacts()).doesNotContain(hashOf(change));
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
            free.addAll(onAnotherThread(() -> List.of(freeContacts(), freeEntries(),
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

        assertThat(free).containsExactly(List.of(), ids(), List.of(slot.getId()), List.of(offer.getId()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sms_dispatches", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT last_error_code FROM notification_outbox", String.class))
                .isEqualTo("TWILIO_HTTP_429");
    }

    @Test
    void aClaimNeverWaitsForTheLockOfAContact() throws Exception {
        SlotOffer offer = data.offer(slot, sameContact.get(0), OfferStatus.PENDING, NOW.plusSeconds(900));
        for (Change change : Change.values()) {
            createLock(hashOf(change));
        }
        try (Held contacts = hold("SELECT contact_hash FROM contact_send_locks FOR UPDATE")) {
            threads.submit(() -> claims.claim(offer.getToken())).get(1, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT status FROM slots", String.class)).isEqualTo("CLAIMED");
    }

    /** The row does not exist yet: all of them try to create it, then take it one after the other. */
    @RepeatedTest(5)
    void theFirstUsersOfAContactDoNotDeadlock() throws Exception {
        jdbc.update("DELETE FROM contact_send_locks");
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
                        user % 2 == 0 ? PHONE : "(514) 555-0101", () -> {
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
        assertThat(contacts()).containsExactly(sha256("SMS:" + PHONE));
    }

    /** The key of an email holds its clinic: an unsubscription does not apply to the others. */
    @Test
    void onlyStoresTheHashOfTheNormalizedContact() {
        jdbc.update("DELETE FROM contact_send_locks");

        apply(Change.STOP);
        apply(Change.UNSUBSCRIBE);

        assertThat(contacts()).containsExactlyInAnyOrder(hashOf(Change.STOP), hashOf(Change.UNSUBSCRIBE));
    }

    /** Anybody can write to the number: a stranger leaves no trace. */
    @Test
    void aStopFromAnUnknownNumberStoresNothing() {
        jdbc.update("DELETE FROM contact_send_locks");

        assertThat(optOuts.optOutSms("+15145559999", OptOutSource.TWILIO_WEBHOOK)).isZero();

        assertThat(contacts()).isEmpty();
    }

    private int apply(Change change) {
        switch (change) {
            case STOP -> optOuts.optOutSms(PHONE, OptOutSource.TWILIO_WEBHOOK);
            case START -> optOuts.optInSms(PHONE, OptOutSource.TWILIO_WEBHOOK);
            case UNSUBSCRIBE -> optOuts.unsubscribeEmailOf(sameContact.get(0).getId(), slot.getClinic().getId(),
                    " Marie@Example.com ");
        }
        return 0;
    }

    /** Computed here again, so that the format cannot change unnoticed: two versions would not exclude each other. */
    private String hashOf(Change change) {
        return sha256(change == Change.UNSUBSCRIBE ? "EMAIL:" + slot.getClinic().getId() + ":" + EMAIL : "SMS:" + PHONE);
    }

    private static String sha256(String key) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void createLock(String hash) {
        jdbc.update("INSERT IGNORE INTO contact_send_locks (contact_hash) VALUES (?)", hash);
    }

    private List<String> contacts() {
        return jdbc.queryForList("SELECT contact_hash FROM contact_send_locks", String.class);
    }

    private List<Long> ids() {
        return sameContact.stream().map(WaitlistEntry::getId).toList();
    }

    private List<Long> freeEntries() {
        return free("SELECT id FROM waitlist_entries", Long.class);
    }

    private List<String> freeContacts() {
        return free("SELECT contact_hash FROM contact_send_locks", String.class);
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
