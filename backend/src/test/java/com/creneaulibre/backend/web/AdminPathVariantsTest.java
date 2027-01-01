package com.creneaulibre.backend.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.creneaulibre.backend.TestData;
import com.creneaulibre.backend.config.RecordingExit;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** Spellings of /api/admin/stats, sent as is to a real Tomcat: MockMvc would skip its own checks of the URL. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "app.admin.emails=boss@creneaulibre.example",
                "app.admin.stats-token=" + AdminPathVariantsTest.TOKEN,
                "spring.datasource.hikari.maximum-pool-size=4"})
@ActiveProfiles("test")
@Import({RecordingExit.Config.class, TestData.class})
class AdminPathVariantsTest {

    static final String TOKEN = "path-variants-token-0123456789-ab";

    private static final String CANONICAL = "/api/admin/stats";
    /** The same path once decoded, hence the same route, behind the same access control. */
    private static final String ENCODED_LETTER = "/api/%61dmin/stats";

    private static final String[] VARIANTS = {
            "/api/admin/stats/", "/api/admin/stats;jsessionid=x", "/api/admin%2Fstats", "/api/ADMIN/stats",
            "/api/admin/Stats", "//api/admin/stats", ENCODED_LETTER};

    @LocalServerPort
    private int port;

    @Autowired
    private TestData data;

    @Autowired
    private ObjectMapper json;

    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    @AfterEach
    void clear() {
        data.clear();
    }

    @Test
    void noVariantBypassesTheAccessControl() throws Exception {
        String[] user = {"Authorization", "Bearer " + register("user@rosemont.example")};
        String[] admin = {"Authorization", "Bearer " + register("boss@creneaulibre.example")};
        Map<String, String[]> refused = new LinkedHashMap<>();
        refused.put("anonymous", new String[0]);
        refused.put("non-admin", user);
        refused.put("wrong token", new String[] {"X-Admin-Token", "wrong"});
        Map<String, String[]> accepted = new LinkedHashMap<>();
        accepted.put("admin session", admin);
        accepted.put("admin token", new String[] {"X-Admin-Token", TOKEN});

        for (String caller : accepted.keySet()) {
            assertThat(status(CANONICAL, accepted.get(caller))).as(caller).isEqualTo(200);
        }
        for (String path : VARIANTS) {
            for (String caller : refused.keySet()) {
                int status = status(path, refused.get(caller));
                System.out.printf("[admin-path-variants] %-32s %-14s %d%n", path, caller, status);
                assertThat(status).as("%s as %s", path, caller).isIn(400, 401, 404);
            }
            for (String caller : accepted.keySet()) {
                int status = status(path, accepted.get(caller));
                System.out.printf("[admin-path-variants] %-32s %-14s %d%n", path, caller, status);
                if (path.equals(ENCODED_LETTER)) {
                    assertThat(status).as("%s as %s", path, caller).isEqualTo(200);
                } else {
                    assertThat(status).as("%s as %s", path, caller).isIn(400, 401, 404);
                }
            }
        }
    }

    private int status(String path, String... headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(path));
        if (headers.length > 0) {
            request.headers(headers);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private String register(String email) throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/api/auth/register"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"clinicName": "Clinic of %1$s", "email": "%1$s", "password": "motdepasse-solide"}
                        """.formatted(email))).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(201);
        return json.readTree(response.body()).get("token").asText();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
