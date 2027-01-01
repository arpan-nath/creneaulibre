package com.creneaulibre.backend.notification;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.creneaulibre.backend.IntegrationTest;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.domain.NotifyChannel;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotStatus;
import com.creneaulibre.backend.domain.WaitlistEntry;
import com.creneaulibre.backend.notification.OfferNotification.Channel;
import com.creneaulibre.backend.repository.WaitlistEntryRepository;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The probe of the QA: two loops of messages to one contact hold its lock almost all the time, so that an opt-out that
 * waited for it could starve. It must be answered at once, and no message may leave after the answer, even though nothing
 * has applied the opt-out to the entries yet.
 */
@IntegrationTest
@TestPropertySource(properties = "app.notifications.twilio.auth-token=" + StopDuringSendingsTest.TOKEN)
@Timeout(60)
class StopDuringSendingsTest {

    static final String TOKEN = "probe-twilio-secret";
    private static final String PATH = "/api/webhooks/twilio/sms";
    private static final String PHONE = "+15145550101";
    private static final String EMAIL = "marie@example.com";
    private static final Duration CALL = Duration.ofMillis(350);

    /** When each message was handed to the provider. */
    private static final List<Long> SENT_AT = new CopyOnWriteArrayList<>();
    private static volatile CountDownLatch thirdMessage;

    @TestBean
    private NotificationSender sender;

    static NotificationSender sender() {
        return notification -> {
            SENT_AT.add(System.nanoTime());
            thirdMessage.countDown();
            try {
                Thread.sleep(CALL);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return DeliveryResult.sent();
        };
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ConsentGatedNotificationSender gate;

    @Autowired
    private TestData data;

    @Autowired
    private WaitlistEntryRepository entries;

    private final ExecutorService threads = Executors.newCachedThreadPool();

    @BeforeEach
    void clear() {
        data.clear();
        SENT_AT.clear();
        thirdMessage = new CountDownLatch(3);
    }

    @AfterEach
    void stop() {
        threads.shutdownNow();
        data.clear();
    }

    @ParameterizedTest
    @EnumSource(Channel.class)
    void anOptOutIsAnsweredAtOnceAndNothingLeavesAfterwards(Channel channel) throws Exception {
        Slot slot = data.slot(SlotStatus.OPEN);
        List<WaitlistEntry> sameContact = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            sameContact.add(entries.save(TestData.consentingEntry(slot.getClinic(), slot.getService(), "Marie", EMAIL,
                    PHONE, NotifyChannel.BOTH, NOW)));
        }
        AtomicBoolean over = new AtomicBoolean();
        List<DeliveryResult> afterwards = new CopyOnWriteArrayList<>();
        AtomicBoolean answered = new AtomicBoolean();
        List<Future<?>> loops = new ArrayList<>();
        for (WaitlistEntry entry : sameContact) {
            loops.add(threads.submit(() -> {
                while (!over.get()) {
                    boolean after = answered.get();
                    DeliveryResult result = gate.send(notification(channel, entry), Optional::empty);
                    if (after) {
                        afterwards.add(result);
                    }
                }
            }));
        }
        assertThat(thirdMessage.await(20, TimeUnit.SECONDS)).isTrue();

        // During the third call. The other loop waits for the contact.
        long start = System.nanoTime();
        MockHttpServletResponse response = mockMvc.perform(optOut(channel, sameContact.get(0))).andReturn().getResponse();
        long end = System.nanoTime();
        answered.set(true);
        Thread.sleep(4 * CALL.toMillis());
        over.set(true);
        for (Future<?> loop : loops) {
            loop.get(20, TimeUnit.SECONDS);
        }

        Duration latency = Duration.ofNanos(end - start);
        long late = SENT_AT.stream().filter(at -> at - end > 0).count();
        System.out.printf("QA probe %s: HTTP %d in %d ms, %d message(s) before the answer, %d after%n", channel,
                response.getStatus(), latency.toMillis(), SENT_AT.size() - late, late);
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(latency).isLessThan(Duration.ofSeconds(1));
        assertThat(late).as("messages that left after the answer").isZero();
        // The loops did go on. The clinic sent the last message: it may know the reason.
        assertThat(afterwards).isNotEmpty().containsOnly(DeliveryResult.refused("OPTED_OUT"));
    }

    private static MockHttpServletRequestBuilder optOut(Channel channel, WaitlistEntry entry) throws Exception {
        return switch (channel) {
            case SMS -> post(PATH).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .param("From", PHONE).param("Body", "STOP").header("X-Twilio-Signature", TwilioSignatures.sign(
                            TOKEN, "http://localhost" + PATH, Map.of("From", PHONE, "Body", "STOP")));
            case EMAIL -> post("/api/public/unsubscribe/" + entry.getUnsubscribeToken());
        };
    }

    private static OfferNotification notification(Channel channel, WaitlistEntry entry) {
        boolean email = channel == Channel.EMAIL;
        return new OfferNotification(channel, email ? EMAIL : PHONE, "http://localhost:3000/claim/abc", "Marie",
                "Clinique Rosemont", "Nettoyage", NOW.plusSeconds(3600), NOW.plusSeconds(1800), entry.getId(),
                email ? "http://localhost:3000/unsubscribe/def" : null,
                email ? "http://localhost:8080/api/public/unsubscribe/def" : null);
    }
}
