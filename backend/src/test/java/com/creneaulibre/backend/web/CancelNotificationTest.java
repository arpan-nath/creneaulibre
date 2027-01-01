package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.notification.DeliveryResult;
import com.creneaulibre.backend.notification.NotificationSender;
import com.creneaulibre.backend.notification.OfferNotification;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.service.SlotService;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/** Envois déclenchés par l'annulation d'un créneau, avec un expéditeur espion. */
@ExtendWith(OutputCaptureExtension.class)
class CancelNotificationTest extends ApiTestSupport {

    private static final List<OfferNotification> SENT = new CopyOnWriteArrayList<>();
    private static volatile NotificationSender behaviour;
    private static volatile TaskExecutor delegate;

    @TestBean
    private NotificationSender sender;

    /** Synchrone par défaut, pour que « aucun envoi » soit vérifiable sans attente. */
    @TestBean(name = "notificationExecutor")
    private TaskExecutor executor;

    static NotificationSender sender() {
        return notification -> behaviour.send(notification);
    }

    static TaskExecutor executor() {
        return task -> delegate.execute(task);
    }

    @Autowired
    private SlotService slots;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private JdbcTemplate jdbc;

    private Session clinic;
    private long slot;

    @BeforeEach
    void bookedSlot() throws Exception {
        SENT.clear();
        behaviour = notification -> {
            SENT.add(notification);
            return DeliveryResult.sent();
        };
        delegate = new SyncTaskExecutor();
        clinic = register("Clinique Rosemont", "admin@rosemont.ca");
        slot = createdId(postAs(clinic.token(), clinic.path("/slots"), slotBody(clinic.serviceId(),
                "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));
    }

    @Test
    void eachOfferIsSentOnTheChannelsChosenByThePatient() throws Exception {
        addPatient("Marie", "\"marie@example.com\"", "\"+15145550001\"", "EMAIL");
        addPatient("Paul", "\"paul@example.com\"", "\"+15145550002\"", "SMS");
        addPatient("Luc", "\"luc@example.com\"", "\"+15145550003\"", "BOTH");

        cancelIsOk(3);

        assertThat(SENT).extracting(OfferNotification::patientName, OfferNotification::channel,
                        OfferNotification::recipient)
                .containsExactly(
                        tuple("Marie", Channel.EMAIL, "marie@example.com"),
                        tuple("Paul", Channel.SMS, "+15145550002"),
                        tuple("Luc", Channel.EMAIL, "luc@example.com"),
                        tuple("Luc", Channel.SMS, "+15145550003"));
        assertThat(SENT.getFirst()).isEqualTo(new OfferNotification(Channel.EMAIL, "marie@example.com",
                "http://localhost:3000/claim/" + tokenOf("Marie"), "Marie", "Clinique Rosemont",
                "Consultation générale", TestData.STARTS_AT, Instant.parse("2027-01-15T12:30:00Z"), entryId("Marie"),
                "http://localhost:3000/unsubscribe/" + unsubscribeTokenOf("Marie"),
                "http://localhost:8080/api/public/unsubscribe/" + unsubscribeTokenOf("Marie"),
                "outbox-" + outboxId("Marie") + "-" + NOW.getEpochSecond()));
        assertThat(SENT.get(1)).extracting(OfferNotification::unsubscribeUrl, OfferNotification::oneClickUnsubscribeUrl)
                .containsOnlyNulls();
    }

    /** Inscriptions antérieures à la validation des coordonnées (v1.2). */
    @Test
    void missingContactDetailsAreSkipped() throws Exception {
        addPatient("Marie", "\"marie@example.com\"", "\"+15145550001\"", "BOTH");
        addPatient("Paul", "\"paul@example.com\"", null, "EMAIL");
        jdbc.update("UPDATE waitlist_entries SET patient_phone = NULL WHERE patient_name = 'Marie'");
        jdbc.update("UPDATE waitlist_entries SET patient_email = NULL WHERE patient_name = 'Paul'");

        // Paul cannot be reached at all: he keeps his turn instead of getting an offer that he would never see.
        cancelIsOk(1);

        assertThat(SENT).extracting(OfferNotification::recipient).containsExactly("marie@example.com");
    }

    @Test
    void nothingIsSentBeforeCommitNorAfterARollback() throws Exception {
        addPatient("Marie", "\"marie@example.com\"", null, "EMAIL");

        transaction.executeWithoutResult(status -> {
            assertThat(slots.cancel(clinic.clinicId(), slot).offersSent()).isEqualTo(1);
            status.setRollbackOnly();
        });
        assertThat(SENT).isEmpty();
        assertThat(count("slot_offers")).isZero();
        assertThat(count("notification_outbox")).isZero();

        transaction.executeWithoutResult(status -> {
            slots.cancel(clinic.clinicId(), slot);
            assertThat(SENT).isEmpty();
        });
        assertThat(SENT).hasSize(1);
    }

    @Test
    void aFailingSenderNeitherBreaksTheResponseNorTheOtherNotifications() throws Exception {
        addPatient("Marie", "\"marie@example.com\"", null, "EMAIL");
        addPatient("Paul", "\"paul@example.com\"", null, "EMAIL");
        behaviour = notification -> {
            SENT.add(notification);
            throw new IllegalStateException("panne");
        };

        cancelIsOk(2);

        assertThat(SENT).hasSize(2);
        assertCommitted(2);
    }

    @Test
    void aRejectingExecutorDoesNotBreakTheResponse() throws Exception {
        addPatient("Marie", "\"marie@example.com\"", null, "EMAIL");
        delegate = task -> {
            throw new TaskRejectedException("arrêt en cours");
        };

        cancelIsOk(1);

        assertCommitted(1);
        // Left to the retry job.
        assertThat(jdbc.queryForMap("SELECT status, attempt_count FROM notification_outbox"))
                .containsEntry("status", "PENDING").containsEntry("attempt_count", 0);
    }

    /**
     * Spring stops the Error after the commit, and logs it: with its message, and with the whole event, were it not for
     * FrameworkExceptionFilter. It also shuts the application down (NotificationExecutorTest). The cancellation is committed, so the response stays a success.
     */
    @Test
    void anErrorOfTheExecutorIsLoggedWithoutAnyPatientData(CapturedOutput output) throws Exception {
        addPatient("Marie", "\"marie@example.com\"", null, "EMAIL");
        delegate = task -> {
            throw new OutOfMemoryError("Refused: Marie, marie@example.com");
        };
        String errorStream = output.getErr();

        cancelIsOk(1);

        assertCommitted(1);
        assertThat(output).contains("TransactionSynchronization.afterCompletion threw exception",
                        "Caused by: java.lang.OutOfMemoryError", "\tat ", "OfferNotificationListener.onOffersCreated")
                .doesNotContain("Marie", "marie@example.com", tokenOf("Marie"));
        // Once by FatalErrorShutdown, then once by Spring.
        assertThat(StringUtils.countOccurrencesOf(output.getAll(), "java.lang.OutOfMemoryError")).isEqualTo(2);
        assertThat(output.getErr()).isEqualTo(errorStream);
    }

    /** Through the real consent gate, which must let the Error through: here, the sender runs in the thread of the request. */
    @Test
    void anErrorOfTheSenderGoesThroughTheConsentGate(CapturedOutput output) throws Exception {
        addPatient("Marie", "\"marie@example.com\"", null, "EMAIL");
        addPatient("Paul", "\"paul@example.com\"", null, "EMAIL");
        behaviour = notification -> {
            SENT.add(notification);
            throw new NoClassDefFoundError("Refused: Marie, marie@example.com");
        };

        cancelIsOk(2);

        // The next one is not sent.
        assertThat(SENT).hasSize(1);
        assertCommitted(2);
        assertThat(output).contains("the application shuts down", "java.lang.NoClassDefFoundError",
                        "ConsentGatedNotificationSender.send")
                .doesNotContain("Échec d'envoi", "Marie", "marie@example.com", tokenOf("Marie"));
    }

    /** L'envoi se fait hors du fil de la requête : un service lent ne retarde pas la réponse. */
    @Test
    void aSlowSenderDoesNotDelayTheResponse() throws Exception {
        addPatient("Marie", "\"marie@example.com\"", null, "EMAIL");
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);
        behaviour = notification -> {
            try {
                if (release.await(10, TimeUnit.SECONDS)) {
                    SENT.add(notification);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            done.countDown();
            return DeliveryResult.sent();
        };
        ExecutorService pool = Executors.newSingleThreadExecutor();
        delegate = pool::execute;
        try {
            cancelIsOk(1);
            assertThat(SENT).isEmpty();

            release.countDown();
            assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(SENT).hasSize(1);
        } finally {
            pool.shutdown();
        }
    }

    /** An anonymous visitor must not trigger any paid SMS or email, but the rest of the demo stays functional. */
    @Test
    void aDemoClinicCreatesOffersWithoutSendingAnything(CapturedOutput output) throws Exception {
        clinic = demo();
        slot = createdId(postAs(clinic.token(), clinic.path("/slots"), slotBody(clinic.serviceId(),
                "2027-01-15T14:30:00Z", "2027-01-15T15:00:00Z")));
        addPatient("Luc", "\"luc@example.com\"", "\"+15145550003\"", "BOTH");

        // Two patients of the demo data are waiting for the same service.
        cancelIsOk(3);

        assertThat(SENT).isEmpty();
        assertThat(count("notification_outbox")).isZero();
        assertThat(jdbc.queryForList("SELECT status FROM slot_offers WHERE slot_id = ?", String.class, slot))
                .containsExactly("PENDING", "PENDING", "PENDING");
        assertThat(jdbc.queryForList("""
                SELECT e.status FROM waitlist_entries e JOIN slot_offers o ON o.waitlist_entry_id = e.id
                WHERE o.slot_id = ?
                """, String.class, slot)).containsExactly("NOTIFIED", "NOTIFIED", "NOTIFIED");
        assertThat(output).contains("Demo clinic " + clinic.clinicId() + ": skipping external notification for offer")
                .doesNotContain("luc@example.com", "+15145550003", "Luc", "courriel.example", tokenOf("Luc"));

        getAs(clinic.token(), clinic.path("/slots/" + slot + "/offers")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[*].claimUrl", hasItem("http://localhost:3000/claim/" + tokenOf("Luc"))));
        postAs(null, "/api/public/offers/" + tokenOf("Luc") + "/claim", null).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM slots WHERE id = ?", String.class, slot))
                .isEqualTo("CLAIMED");
        assertThat(SENT).isEmpty();
    }

    private void cancelIsOk(int offers) throws Exception {
        postAs(clinic.token(), clinic.path("/slots/" + slot + "/cancel"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slot.status").value("OPEN"))
                .andExpect(jsonPath("$.offersSent").value(offers));
    }

    private void assertCommitted(int offers) {
        assertThat(jdbc.queryForObject("SELECT status FROM slots", String.class)).isEqualTo("OPEN");
        assertThat(count("slot_offers")).isEqualTo(offers);
        assertThat(jdbc.queryForList("SELECT status FROM waitlist_entries", String.class)).containsOnly("NOTIFIED");
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private long entryId(String patientName) {
        return jdbc.queryForObject("SELECT id FROM waitlist_entries WHERE patient_name = ?", Long.class, patientName);
    }

    private long outboxId(String patientName) {
        return jdbc.queryForObject("""
                SELECT n.id FROM notification_outbox n JOIN slot_offers o ON o.id = n.offer_id
                JOIN waitlist_entries e ON e.id = o.waitlist_entry_id WHERE e.patient_name = ?
                """, Long.class, patientName);
    }

    private String unsubscribeTokenOf(String patientName) {
        return jdbc.queryForObject(
                "SELECT unsubscribe_token FROM waitlist_entries WHERE patient_name = ?", String.class, patientName);
    }

    private String tokenOf(String patientName) {
        return jdbc.queryForObject("""
                SELECT o.token FROM slot_offers o JOIN waitlist_entries e ON e.id = o.waitlist_entry_id
                WHERE e.patient_name = ?
                """, String.class, patientName);
    }

    private void addPatient(String name, String email, String phone, String channel) throws Exception {
        createdId(postAs(clinic.token(), clinic.path("/waitlist"), """
                {"serviceId": %d, "patientName": "%s", "patientEmail": %s, "patientPhone": %s, "notifyChannel": "%s",
                 "smsConsentAttested": true, "emailConsentAttested": true}
                """.formatted(clinic.serviceId(), name, email, phone, channel)));
    }
}
