package com.creneaulibre.backend.web;

import static com.creneaulibre.backend.FixedClockConfig.NOW;
import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.FixedClockConfig;
import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.config.RecordingExit;
import com.creneaulibre.backend.domain.OfferStatus;
import com.creneaulibre.backend.domain.Slot;
import com.creneaulibre.backend.domain.SlotStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * What the clients receive when no connection is free, with the connection-timeout of application.yml: 503 SERVICE_BUSY
 * after about 3 seconds, before the 15 seconds after which the frontend gives up, and nothing was done. With a real
 * server: the routes that need a session fail in a filter, whose errors end in /error, which MockMvc does not do.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.hikari.maximum-pool-size=4", "app.cors.allowed-origins=" + PoolTimeoutTest.ORIGIN})
@ActiveProfiles("test")
@Import({FixedClockConfig.class, RecordingExit.Config.class, TestData.class})
@Timeout(60)
class PoolTimeoutTest {

    static final String ORIGIN = "https://app.example";

    @LocalServerPort
    private int port;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TestData data;

    @Autowired
    private ObjectMapper json;

    private final HttpClient client = HttpClient.newHttpClient();
    private final List<Connection> taken = new ArrayList<>();

    @BeforeEach
    void clear() {
        data.clear();
    }

    @AfterEach
    void releaseAndClear() throws Exception {
        releaseConnections();
        client.close();
        data.clear();
    }

    @Test
    void aClaimFailsFastWithoutClaimingAnythingAndCanBeTriedAgain() throws Exception {
        Slot slot = data.slot(SlotStatus.OPEN);
        String offer = "/api/public/offers/"
                + data.offer(slot, "Marie", OfferStatus.PENDING, NOW.plusSeconds(900)).getToken();
        takeAllTheConnections();

        failsFast("POST", offer + "/claim", null);
        // What the frontend asks next, to know whether the claim was recorded.
        failsFast("GET", offer, null);

        releaseConnections();
        assertThat(jdbc.queryForObject("SELECT status FROM slots", String.class)).isEqualTo("OPEN");
        assertThat(send("POST", offer + "/claim", null, "").statusCode()).isEqualTo(200);
    }

    @Test
    void aRouteWithASessionFailsFastInTheSameWay() throws Exception {
        HttpResponse<String> registered = send("POST", "/api/auth/register", null, """
                {"clinicName": "Clinique Rosemont", "email": "admin@rosemont.ca", "password": "motdepasse-solide"}""");
        assertThat(registered.statusCode()).isEqualTo(201);
        JsonNode session = json.readTree(registered.body());
        String slots = "/api/clinics/" + session.get("clinicId").asLong() + "/slots";
        String token = session.get("token").asText();
        assertThat(send("GET", slots, token, "").statusCode()).isEqualTo(200);
        takeAllTheConnections();

        failsFast("GET", slots, token);
        // Another filter, which reads the account of the session by itself.
        failsFast("GET", "/api/admin/stats", token);
        // Needs no connection: an overloaded instance is not restarted by its health check.
        assertThat(send("GET", "/api/health", null, "").statusCode()).isEqualTo(200);
    }

    private void failsFast(String method, String path, String token) throws Exception {
        long start = System.nanoTime();
        HttpResponse<String> response = send(method, path, token, "");
        Duration time = Duration.ofNanos(System.nanoTime() - start);

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).isEqualTo("{\"code\":\"SERVICE_BUSY\",\"message\":\"Service momentanément occupé, "
                + "réessayez dans quelques secondes.\"}");
        assertThat(response.headers().allValues("Retry-After")).containsExactly("2");
        // Without it, the browser would hide the answer from the frontend.
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).contains(ORIGIN);
        assertThat(time).isBetween(Duration.ofMillis(2_900), Duration.ofSeconds(6));
    }

    private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Origin", ORIGIN).header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void takeAllTheConnections() throws Exception {
        for (int i = 0; i < dataSource.unwrap(HikariDataSource.class).getMaximumPoolSize(); i++) {
            taken.add(dataSource.getConnection());
        }
    }

    private void releaseConnections() throws Exception {
        for (Connection connection : taken) {
            connection.close();
        }
        taken.clear();
    }
}
