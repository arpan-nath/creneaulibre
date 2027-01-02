package com.creneaulibre.backend.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

public class StripeClientErrorsTest {

    static StripeClient client(RestClient.Builder builder, int port) {
        return new StripeClient(builder, new StripeProperties(
                "sk_test_secret", "whsec_secret", "price_solo", "price_clinic", "http://127.0.0.1:" + port),
                Duration.ofSeconds(20));
    }

    /** An Error wrapped in a RuntimeException by the HTTP client is thrown again, never turned into a 502. */
    @ParameterizedTest
    @ValueSource(strings = {"out-of-memory", "assertion", "linkage"})
    void aWrappedErrorOfTheHttpClientIsNotSwallowed(String kind) {
        for (boolean portal : List.of(false, true)) {
            Error error = switch (kind) {
                case "out-of-memory" -> new OutOfMemoryError("synthetic");
                case "assertion" -> new AssertionError("synthetic");
                default -> new LinkageError("synthetic");
            };
            AtomicInteger calls = new AtomicInteger();
            StripeClient client = client(RestClient.builder().requestInterceptor((request, body, execution) -> {
                calls.incrementAndGet();
                throw new RuntimeException("synthetic wrapper", error);
            }), 1);

            Throwable thrown = catchThrowable(() -> {
                if (portal) {
                    client.createPortalSession(new LinkedMultiValueMap<>());
                } else {
                    client.createCheckoutSession(new LinkedMultiValueMap<>());
                }
            });

            assertThat(calls).hasValue(1);
            assertThat(thrown).isSameAs(error);
        }
    }

    /** A local server that accepts connections and never answers. */
    public static final class SilentServer implements AutoCloseable {
        final ServerSocket server;
        private final List<Socket> sockets = new ArrayList<>();
        public final AtomicInteger accepted = new AtomicInteger();

        public SilentServer() throws Exception {
            server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            Thread.ofPlatform().daemon().start(() -> {
                while (!server.isClosed()) {
                    try {
                        Socket socket = server.accept();
                        synchronized (sockets) {
                            sockets.add(socket);
                        }
                        accepted.incrementAndGet();
                    } catch (Exception closed) {
                        return;
                    }
                }
            });
        }

        public int port() {
            return server.getLocalPort();
        }

        @Override
        public void close() throws Exception {
            server.close();
            synchronized (sockets) {
                for (Socket socket : sockets) {
                    socket.close();
                }
            }
        }
    }

    public static int closedPort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            return socket.getLocalPort();
        }
    }

    public static SilentServer silentServer() throws Exception {
        return new SilentServer();
    }

    /** Replaces the package-private StripeClient of the billing service for one test. */
    public static AutoCloseable redirectToPort(BillingService billing, int port) {
        return redirect(billing, client(RestClient.builder(), port));
    }

    /** Uses the Stripe client created by a small Spring context, with the given test property, and the silent server. */
    public static AutoCloseable redirectToPortWithConfiguredTimeout(BillingService billing, int port, String timeoutProperty) {
        var context = new AnnotationConfigApplicationContext();
        try {
            String[] parts = timeoutProperty.split("=", 2);
            context.getEnvironment().getPropertySources().addFirst(
                    new MapPropertySource("stripe-timeout-test",
                            Map.of(parts[0], parts[1])));
            context.getBeanFactory().setConversionService(
                    ApplicationConversionService.getSharedInstance());
            context.registerBean(RestClient.Builder.class, () -> RestClient.builder());
            context.registerBean(StripeProperties.class, () -> new StripeProperties(
                    "sk_test_secret", "whsec_secret", "price_solo", "price_clinic", "http://127.0.0.1:" + port));
            context.registerBean("stripePropertyPlaceholder", PropertySourcesPlaceholderConfigurer.class);
            context.register(StripeClient.class);
            context.refresh();
            AutoCloseable restore = redirect(billing, context.getBean(StripeClient.class));
            return () -> {
                try {
                    restore.close();
                } finally {
                    context.close();
                }
            };
        } catch (RuntimeException ex) {
            context.close();
            throw ex;
        }
    }

    private static AutoCloseable redirect(BillingService billing, StripeClient replacement) {
        Object target = org.springframework.aop.support.AopUtils.isAopProxy(billing)
                ? org.springframework.test.util.AopTestUtils.getUltimateTargetObject(billing)
                : billing;
        Object previous = org.springframework.test.util.ReflectionTestUtils.getField(target, "client");
        org.springframework.test.util.ReflectionTestUtils.setField(target, "client", replacement);
        return () -> org.springframework.test.util.ReflectionTestUtils.setField(target, "client", previous);
    }
}
