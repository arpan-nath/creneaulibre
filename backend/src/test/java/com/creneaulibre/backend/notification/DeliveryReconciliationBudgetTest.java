package com.creneaulibre.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.creneaulibre.backend.notification.NotificationOutbox.UnresolvedDelivery;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/** A slow Twilio answer cannot make a reconciliation pass longer than its budget. Local server only. */
class DeliveryReconciliationBudgetTest {

    private static final Instant NOW = Instant.parse("2027-01-15T12:00:00Z");

    @Test
    void aSlowTwilioIsCutWhenTheBudgetOfThePassEnds() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            int number = requests.incrementAndGet();
            try {
                if (number == 1) {
                    Thread.sleep(1200);
                } else {
                    release.await(4, TimeUnit.SECONDS);
                }
                byte[] body = "{\"status\":\"sent\"}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        server.start();
        try {
            NotificationOutbox outbox = mock(NotificationOutbox.class);
            TwilioDeliveryRecorder recorder = mock(TwilioDeliveryRecorder.class);
            // Offer already ended: the GET is the last one, and a timeout must not give up without an answer.
            when(outbox.findDeliveriesToReconcile(any(), anyInt())).thenReturn(List.of(
                    new UnresolvedDelivery(1, "SM1", NOW.minusSeconds(300), NOW.plusSeconds(600)),
                    new UnresolvedDelivery(2, "SM2", NOW.minusSeconds(3600), NOW.minusSeconds(1800)),
                    new UnresolvedDelivery(3, "SM3", NOW.minusSeconds(300), NOW.plusSeconds(600))));
            when(outbox.claimDeliveryCheck(anyLong(), any(), any(), any())).thenReturn(true);
            var twilio = new NotificationProperties.Twilio("ACbudget", "budget-secret", "+15005550006", null, null);
            var client = new TwilioMessageStatusClient(
                    NotificationHttp.client(RestClient.builder(), Duration.ofSeconds(2), Duration.ofSeconds(5)),
                    URI.create("http://localhost:" + server.getAddress().getPort()), twilio);
            var job = new DeliveryReconciliationJob(outbox, recorder, mock(OpsAlertService.class), Optional.of(client),
                    Clock.fixed(NOW, ZoneOffset.UTC));
            assertThat(DeliveryReconciliationJob.PASS_BUDGET).isEqualTo(Duration.ofSeconds(20));
            job.passBudget = Duration.ofSeconds(2);

            long start = System.nanoTime();
            job.reconcileDue();
            Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

            assertThat(elapsed).isLessThan(Duration.ofSeconds(3));
            assertThat(requests).hasValue(2);
            verify(outbox, never()).markDeliveryUnresolved(anyLong(), any());
            verify(outbox).releaseDeliveryCheck(2);
            verify(outbox, never()).claimDeliveryCheck(org.mockito.ArgumentMatchers.eq(3L), any(), any(), any());
        } finally {
            release.countDown();
            server.stop(0);
            executor.shutdownNow();
        }
    }
}
