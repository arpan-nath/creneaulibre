package com.creneaulibre.backend.web;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Stripe is configured and replaced by a local HTTP server, shared by the subclasses like their Spring context. */
abstract class StripeApiTestSupport extends ApiTestSupport {

    static final String SECRET_KEY = "sk_test_secret";
    static final String WEBHOOK_SECRET = "whsec_secret";
    static final String PRICE_SOLO = "price_solo";
    static final String PRICE_CLINIC = "price_clinic";

    record StripeCall(String method, String path, String authorization, String contentType, Map<String, String> form) {
    }

    static final List<StripeCall> CALLS = new CopyOnWriteArrayList<>();
    static volatile int stripeStatus;
    static volatile String stripeBody;

    private static final HttpServer STRIPE = startStripe();

    @Autowired
    JdbcTemplate jdbc;

    Session clinic;

    @DynamicPropertySource
    static void stripeProperties(DynamicPropertyRegistry registry) {
        registry.add("app.stripe.secret-key", () -> SECRET_KEY);
        registry.add("app.stripe.webhook-secret", () -> WEBHOOK_SECRET);
        registry.add("app.stripe.price-id-solo", () -> PRICE_SOLO);
        registry.add("app.stripe.price-id-clinic", () -> PRICE_CLINIC);
        registry.add("app.stripe.api-base-url", () -> "http://127.0.0.1:" + STRIPE.getAddress().getPort());
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> 8);
    }

    @BeforeEach
    void registerClinic() throws Exception {
        CALLS.clear();
        stripeStatus = 200;
        stripeBody = "{\"id\": \"cs_1\", \"url\": \"https://checkout.stripe.com/c/pay/cs_1\"}";
        clinic = register("Clinique Rosemont", "admin@rosemont.ca");
    }

    void setStripeIds(String customerId, String subscriptionId) {
        jdbc.update("UPDATE clinics SET stripe_customer_id = ?, stripe_subscription_id = ? WHERE id = ?",
                customerId, subscriptionId, clinic.clinicId());
    }

    void setSubscription(String plan, String status) {
        jdbc.update("UPDATE clinics SET subscription_plan = ?, subscription_status = ? WHERE id = ?",
                plan, status, clinic.clinicId());
    }

    private static HttpServer startStripe() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> form = new TreeMap<>();
                Arrays.stream(body.split("&")).map(pair -> pair.split("=", 2))
                        .forEach(pair -> form.put(decode(pair[0]), decode(pair[1])));
                CALLS.add(new StripeCall(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                        exchange.getRequestHeaders().getFirst("Authorization"),
                        exchange.getRequestHeaders().getFirst("Content-Type"), form));
                byte[] response = stripeBody.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(stripeStatus, response.length);
                exchange.getResponseBody().write(response);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
